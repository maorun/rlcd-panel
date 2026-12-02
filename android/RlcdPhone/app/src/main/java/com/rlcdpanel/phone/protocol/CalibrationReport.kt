package com.rlcdpanel.phone.protocol

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Markdown record of the calibration state: the `VERSION` reply, the offset and gain keys of `CONFIG CHANGED`, the
 * newest `SPREAD` reply, the `CALIB AGE` reply and the stored salt results. Each part shows the UTC time of its read; a
 * missing part shows `--`. Same layout as `CalibrationReport.swift` of the macOS app; `tests/fixtures/calibration_report_sample.md`
 * holds the shared text that both test suites compare.
 */
object CalibrationReport {
    /** One reply with the time of its read in epoch milliseconds. A null [value] is a missing part. */
    data class Part<out T>(val value: T?, val readMs: Long?)

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    /** Keys of `CONFIG CHANGED` that the report lists: the temperature and humidity offsets and the humidity gains. */
    fun isCalibrationKey(key: String): Boolean =
        key.endsWith("temp_offset_c") || key.endsWith("rh_offset_pct") || key.endsWith("rh_gain")

    /** UTC time text of a part, `--` without a time. The format is fixed so that it does not depend on the locale. */
    fun dateText(epochMs: Long?): String =
        if (epochMs == null) "--" else TIME.format(Instant.ofEpochMilli(epochMs))

    /** The Markdown text. [generatedMs] is the time of the export. */
    fun render(
        generatedMs: Long,
        version: Part<VersionReply>,
        changed: Part<List<ConfigChangedEntry>>,
        spread: Part<SpreadReply>,
        age: Part<List<CalibrationAgeRow>>,
        salt: Part<SaltReply>,
        saltMagnesium: Part<SaltReply>
    ): String {
        val out = ArrayList<String>()
        out += listOf("# Calibration report", "", "Generated: ${dateText(generatedMs)}", "")
        out += versionSection(version)
        out += keySection(changed)
        out += spreadSection(spread)
        out += ageSection(age)
        out += listOf("## Salt check", "")
        out += saltLines("NaCl (75 %RH)", salt)
        out += saltLines("MgCl2 (33 %RH)", saltMagnesium)
        return out.joinToString("\n") + "\n"
    }

    /** Table cell text: a bar or a backslash of a sensor name or a value must not break the row. */
    internal fun cell(text: String): String = text.replace("\\", "\\\\").replace("|", "\\|")

    private fun heading(title: String, part: Part<*>): List<String> =
        listOf("## $title", "", "Read: ${if (part.value != null) dateText(part.readMs) else "--"}", "")

    private fun versionSection(part: Part<VersionReply>): List<String> {
        val out = heading("Firmware", part)
        val v = part.value ?: return out + listOf("--", "")
        return out + listOf(
            "- Firmware: ${v.firmware}", "- Git: ${v.git}", "- Core: ${v.core}", "- State: ${v.state}", "- Built: ${v.built}", ""
        )
    }

    private fun keySection(part: Part<List<ConfigChangedEntry>>): List<String> {
        val out = heading("Offsets and gains", part)
        val entries = part.value ?: return out + listOf("--", "")
        val keys = entries.filter { isCalibrationKey(it.key) }
        if (keys.isEmpty()) return out + listOf("No offset or gain differs from the default.", "")
        return out + listOf("| Key | Value |", "| --- | --- |") + keys.map { "| ${cell(it.key)} | ${cell(it.value)} |" } + listOf("")
    }

    private fun spreadSection(part: Part<SpreadReply>): List<String> {
        val out = heading("Co-location spread", part)
        val reply = part.value ?: return out + listOf("--", "")
        return when (val o = reply.outcome) {
            is SpreadReply.Outcome.Skipped -> out + listOf("Skipped: ${o.sensors} sensor(s) with enough samples.", "")
            is SpreadReply.Outcome.SkippedSamples ->
                out + listOf("Skipped: ${o.samples} of ${SpreadCommand.QUICK_SAMPLES} samples.", "")
            is SpreadReply.Outcome.Measured ->
                out + listOf(
                    "Sensors: ${o.sensors}, median ${o.tempMedian} C and ${o.rhMedian} %RH", "",
                    "| Sensor | Temp dev (C) | RH dev (%RH) | Result |", "| --- | --- | --- | --- |"
                ) + o.rows.map {
                    "| ${cell(it.name)} | ${it.tempDev} | ${it.rhDev} | ${if (it.isOutlier) "OUTLIER" else "OK"} |"
                } + listOf("")
        }
    }

    private fun ageSection(part: Part<List<CalibrationAgeRow>>): List<String> {
        val out = heading("Calibration age", part)
        val rows = part.value ?: return out + listOf("--", "")
        return out + listOf("| Sensor | Name | Date | Days |", "| --- | --- | --- | --- |") + rows.map {
            "| ${it.sensor} | ${cell(it.name)} | ${it.date ?: "--"} | ${it.days?.toString() ?: "--"} |"
        } + listOf("")
    }

    private fun saltLines(title: String, part: Part<SaltReply>): List<String> {
        val out = ArrayList<String>()
        out += listOf("### $title", "", "Read: ${if (part.value != null) dateText(part.readMs) else "--"}", "")
        val reply = part.value ?: return out + listOf("--", "")
        when (val o = reply.outcome) {
            is SaltReply.Outcome.Measured -> {
                val m = o.measurement
                out += listOf(
                    "- Sensor: ${m.name}", "- Hours: ${m.hours}", "- RH mean: ${m.rhMean} %RH", "- RH span: ${m.rhSpan} %RH",
                    "- Temperature mean: ${m.tempMean} C", "- Reference: ${m.reference} %RH"
                )
                o.proposal?.let { out += "- Proposal: ${it.key}=${it.value}" }
            }
            is SaltReply.Outcome.Skipped -> out += "Skipped: ${o.name} has ${o.hours} hour(s)."
            is SaltReply.Outcome.Unstable -> out += "Unstable: ${o.name} has a span of ${o.span} %RH."
        }
        return out + listOf("")
    }
}

/** Time of the last good read of each part of the report. A part that the app clears keeps its time; the report ignores a time without a value. */
class CalibrationReadLog {
    enum class Part { VERSION, CONFIG_CHANGED, SPREAD, CALIB_AGE, SALT, SALT_MAGNESIUM }

    private val times = HashMap<Part, Long>()

    fun record(part: Part, epochMs: Long) { times[part] = epochMs }

    fun time(part: Part): Long? = times[part]

}
