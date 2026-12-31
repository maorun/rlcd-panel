package com.rlcdpanel.watch.protocol

import java.util.Locale

/** One text report of the last `VERSION`, `STATUS`, `REJECTS` and `SELFTEST` replies for a fault report. A missing reply gives `--`. */
object DiagnosticsReport {
    const val HIDDEN = "<hidden>"

    /**
     * Joins the summary lines. The report holds no Wi-Fi or `NTP` data. Sensor names and foreign MACs
     * show as `<hidden>` in the rows, unless [includeNames] is true.
     * [reception] adds a `## RECEPTION` section after all other sections. A null value leaves it out.
     * [missing] replaces `--` for a reply that was not read (the watch passes `not read`).
     * With [showMissingReception] a null [reception] gives the section with the [missing] text.
     * [calibrationAge] adds a `## Calibration age` section after the reception section. A null value leaves it out.
     * [crash] adds a `## CRASH` section after the calibration age section. A null value leaves it out, unless
     * [showMissingCrash] is true: then the section holds the [missing] text.
     * [title] is the first line of the report.
     * The data is the last read; the report sends no command.
     */
    fun build(version: VersionReply?, status: StatusReply?, rejects: RejectsLog?, includeNames: Boolean = false, selfTest: SelfTestReply? = null, reception: List<ReceptionRow>? = null, missing: String = "--", showMissingReception: Boolean = false, title: String = "RLCD Phone Diagnostics", calibrationAge: List<CalibrationAgeRow>? = null, crash: CrashOutcome? = null, showMissingCrash: Boolean = false): String {
        val out = ArrayList<String>()
        out.add(title)
        out.add(
            if (version == null) "Firmware: $missing"
            else "Firmware: ${version.firmware} (${version.git}), state ${version.state}, built ${version.built}"
        )
        if (status == null) {
            out.add("Sensors: $missing")
            out.add("SD: $missing")
        } else {
            for (s in status.sensors) out.add(sensorLine(s, includeNames))
            out.add(
                "SD: status ${status.sdStatus ?: "--"}, free ${status.sdFreeMb?.let { "$it MB" } ?: "--"}"
            )
            status.reset?.let { out.add("Reset: ${it.reason}, abnormal ${it.abnormalCount ?: "--"}") }
            status.shtc3?.let {
                out.add("SHTC3: nack ${it.nack}, short ${it.shortReads}, crc ${it.crc}, run ${it.run}, retried ${it.retried}")
            }
            status.latch?.let { out.add(badgeSummary(it)) }
            status.noise?.let {
                out.add("Noise: ${it.db ?: "--"} dB (${it.band})")
            }
        }
        out.add("")
        out.add("## REJECTS")
        if (rejects == null) {
            out.add(missing)
        } else {
            out.add(RejectsReply.HEADER)
            for (r in rejects.rows) {
                out.add("${if (includeNames) r.mac else HIDDEN},${r.format},${r.reason.wire},${r.count}")
            }
            if (rejects.dropped > 0) out.add("DROPPED,${rejects.dropped}")
        }
        out.add("")
        out.add("## SELFTEST")
        if (selfTest == null) {
            out.add("Self-test: $missing")
        } else {
            for (c in selfTest.checks) out.add("CHECK ${c.name} ${c.state.wire} ${c.detail}".trimEnd())
            out.add("Self-test: ${if (selfTest.passed) "passed" else "FAILED"}, ${selfTest.pass} ok, ${selfTest.fail} failed")
        }
        if (reception != null || showMissingReception) {
            out.add("")
            out.add("## RECEPTION")
            if (reception == null) out.add(missing)
            else for (r in reception) {
                val name = if (r.name.isEmpty()) "--" else if (includeNames) r.name else HIDDEN
                out.add("slot ${r.slot} $name ${r.received}/${r.scans}")
            }
        }
        if (calibrationAge != null) {
            out.add("")
            out.add("## Calibration age")
            for (r in calibrationAge) out.add(calibrationAgeLine(r, includeNames))
        }
        if (crash != null || showMissingCrash) {
            out.add("")
            out.add("## CRASH")
            out.addAll(CrashReply.reportLines(crash, missing))
        }
        return out.joinToString("\n") + "\n"
    }

    /** `<name>: <date> (<N> days)` or `<name>: not calibrated`. An unnamed sensor shows `Sensor <N>`; a name shows as `<hidden>` unless [includeNames]. */
    private fun calibrationAgeLine(r: CalibrationAgeRow, includeNames: Boolean): String {
        val name = if (r.name.isEmpty()) "Sensor ${r.sensor}" else if (includeNames) r.name else HIDDEN
        val date = r.date ?: return "$name: not calibrated"
        return if (r.days == null) "$name: $date" else "$name: $date (${r.days} days)"
    }

    /** `Panel badges: 1 V; 4 BAT LOW` (sensor number, then its badges) or `Panel badges: none`. */
    private fun badgeSummary(latch: LatchState): String {
        val parts = (0 until LatchState.SENSOR_COUNT).mapNotNull { i ->
            latch.badges(i).takeIf { it.isNotEmpty() }?.let { "$i ${it.joinToString(", ")}" }
        }
        return "Panel badges: " + if (parts.isEmpty()) "none" else parts.joinToString("; ")
    }

    private fun sensorLine(s: StatusSensor, includeNames: Boolean): String {
        val name = if (includeNames) s.name else HIDDEN
        return "Sensor ${s.index} $name: temp=${num(s.temperature)} rh=${num(s.humidity)} " +
            "bat=${int(s.battery)} rssi=${int(s.rssi)} age=${int(s.ageSeconds)} " +
            "state=${s.state ?: "--"} mold_h=${s.moldHours ?: "--"}"
    }

    private fun num(v: Double?): String = v?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "--"
    private fun int(v: Double?): String = v?.let { it.toInt().toString() } ?: "--"
}
