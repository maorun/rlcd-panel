package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as `CalibrationReportTests.swift` of the macOS app; both suites compare `calibration_report_sample.md`. */
class CalibrationReportTest {
    private val generated = 1_795_000_000_000L
    private val read = 1_794_990_000_000L

    private fun lines(name: String) = Fixtures.file(name).readLines().filter { it.isNotEmpty() && !it.startsWith("CRC32") }

    private val version = VersionReply.parse(listOf("VERSION fw=1.0.0 git=abc123 core=3.3.12 state=88 built=2026-11-28"))
    private val none = CalibrationReport.Part(null, null)

    private fun empty() = CalibrationReport.render(generated, none, none, none, none, none, none)

    private fun render(
        version: CalibrationReport.Part<VersionReply> = none,
        changed: CalibrationReport.Part<List<ConfigChangedEntry>> = none,
        spread: CalibrationReport.Part<SpreadReply> = none,
        age: CalibrationReport.Part<List<CalibrationAgeRow>> = none,
        salt: CalibrationReport.Part<SaltReply> = none,
        mg: CalibrationReport.Part<SaltReply> = none
    ) = CalibrationReport.render(generated, version, changed, spread, age, salt, mg)

    @Test
    fun fixtureReportMatchesTheSharedGoldenText() {
        val nacl = SaltReply.parse(listOf("SALT slot1 hours=6 rh_mean=73.0 rh_span=0.4 temp_mean=21.0 reference=75.5"))
        val text = render(
            version = CalibrationReport.Part(version, read),
            changed = CalibrationReport.Part(ConfigChangedReply.parse(lines("config_changed_reply_sample.txt")), read),
            spread = CalibrationReport.Part(SpreadReply.parse(lines("spread_reply_sample.txt")), read),
            age = CalibrationReport.Part(CalibrationAgeReply.parse(lines("calib_age_reply_sample.txt")), read),
            salt = CalibrationReport.Part(nacl, read)
        )
        assertEquals(Fixtures.file("calibration_report_sample.md").readText(), text)
    }

    @Test
    fun keyThatIsNotACalibrationKeyStaysOut() {
        val text = render(changed = CalibrationReport.Part(ConfigChangedReply.parse(lines("config_changed_reply_sample.txt")), read))
        assertTrue(text.contains("| temp_offset_c | 2.25 |"))
        assertFalse(text.contains("mold_alert_limit_rh"))
        assertFalse(text.contains("slot1_name"))
    }

    @Test
    fun missingReportHasFixedText() {
        val part = "Read: --\n\n--\n\n"
        assertEquals(
            "# Calibration report\n\nGenerated: ${CalibrationReport.dateText(generated)}\n\n" +
                "## Firmware\n\n$part## Offsets and gains\n\n$part## Co-location spread\n\n$part## Calibration age\n\n$part" +
                "## Salt check\n\n### NaCl (75 %RH)\n\n$part### MgCl2 (33 %RH)\n\n${part.dropLast(1)}\n",
            empty()
        )
    }

    @Test
    fun valueWithoutDateShowsDateDashOnlyAndDateWithoutValueIsIgnored() {
        val text = render(version = CalibrationReport.Part(version, null), changed = CalibrationReport.Part(null, read))
        assertTrue(text.contains("## Firmware\n\nRead: --\n\n- Firmware: 1.0.0"))
        assertTrue(text.contains("## Offsets and gains\n\nRead: --\n\n--"))
    }

    @Test
    fun emptyKeyListSkippedSpreadAndSaltTexts() {
        val text = render(
            changed = CalibrationReport.Part(listOf(ConfigChangedEntry("mold_alert_limit_rh", "65")), read),
            spread = CalibrationReport.Part(SpreadReply(SpreadReply.Outcome.Skipped(2)), read),
            salt = CalibrationReport.Part(SaltReply.parse(listOf("SKIP slot1 hours=3")), read),
            mg = CalibrationReport.Part(SaltReply.parse(listOf("UNSTABLE slot1 span=1.5")), read)
        )
        assertTrue(text.contains("No offset or gain differs from the default."))
        assertTrue(text.contains("Skipped: 2 sensor(s) with enough samples."))
        assertTrue(text.contains("Skipped: slot1 has 3 hour(s)."))
        assertTrue(text.contains("Unstable: slot1 has a span of 1.5 %RH."))
        val quick = render(spread = CalibrationReport.Part(SpreadReply(SpreadReply.Outcome.SkippedSamples(11)), read))
        assertTrue(quick.contains("Skipped: 11 of 12 samples."))
    }

    @Test
    fun tableCellsEscapeBarAndBackslash() {
        val text = render(changed = CalibrationReport.Part(listOf(ConfigChangedEntry("slot1_rh_gain", "a|b\\c")), read))
        assertTrue(text.contains("| slot1_rh_gain | a\\|b\\\\c |"))
    }

    @Test
    fun ageCellsEscapeBar() {
        val rows = listOf(CalibrationAgeRow(0, "Cel|lar", "2026-11-28", 0))
        val text = render(age = CalibrationReport.Part(rows, read))
        assertTrue(text.contains("| 0 | Cel\\|lar | 2026-11-28 | 0 |"))
    }

    @Test
    fun calibrationKeySelection() {
        for (k in listOf("temp_offset_c", "rh_offset_pct", "slot5_temp_offset_c", "slot3_rh_offset_pct", "usb_temp_offset_c", "rh_gain", "slot2_rh_gain")) {
            assertTrue(k, CalibrationReport.isCalibrationKey(k))
        }
        for (k in listOf("battery_offset_mv", "wake_interval_s", "slot1_name")) assertFalse(k, CalibrationReport.isCalibrationKey(k))
    }

    @Test
    fun readLogKeepsTheNewestTimeOfEachPart() {
        val log = CalibrationReadLog()
        assertNull(log.time(CalibrationReadLog.Part.SPREAD))
        log.record(CalibrationReadLog.Part.SPREAD, read)
        log.record(CalibrationReadLog.Part.SPREAD, generated)
        assertEquals(generated, log.time(CalibrationReadLog.Part.SPREAD))
    }
}
