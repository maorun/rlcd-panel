package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSchemaTest {
    private fun template(): List<String> =
        Fixtures.file("config_backup_sample.ini").parentFile.parentFile.parentFile
            .resolve("docs/config.example.ini").readLines()

    private fun replyStatus(line: String): ConsoleReply = ConsoleReply.Status(line)

    @Test
    fun eachTemplateKeyIsInTheSchemaOnceWithTheTemplateDefault() {
        val active = template().filter { it.matches(Regex("^[a-z0-9_]+=.*")) }
            .associate { it.substringBefore('=') to it.substringAfter('=').trim() }
        val commented = template().filter { it.matches(Regex("^# [a-z0-9_]+=.*")) }.map { it.removePrefix("# ").substringBefore('=') }
        assertTrue(active.size > 20)
        for (key in active.keys + commented) {
            assertEquals("$key must occur once in the schema", 1, ConfigSchema.entries.count { it.key == key })
        }
        for ((key, value) in active) {
            val entry = ConfigSchema.entry(key)!!
            assertNull("$key=$value rejected", ConfigSchema.validate(key, value))
            val a = CalibrationKeys.parseNumber(value)
            val b = CalibrationKeys.parseNumber(entry.defaultValue)
            assertTrue("$key default ${entry.defaultValue} differs from template $value", if (a != null && b != null) a == b else value == entry.defaultValue)
        }
    }

    @Test
    fun schemaHasOneEntryForEachKeyInMacOsOrderWithTexts() {
        val macKeys = Fixtures.file("config_backup_sample.ini").readLines().map { it.removePrefix("# ").substringBefore('=') }
        assertEquals(macKeys, ConfigSchema.keys)
        assertEquals(ConfigSchema.keys.size, ConfigSchema.keys.toSet().size)
        assertEquals(ConfigKeys.keys, ConfigSchema.keys)
        assertTrue(ConfigSchema.entries.all { it.description.isNotBlank() })
        assertEquals(ConfigSchema.entries.size, ConfigCategory.values().sumOf { ConfigSchema.entries(it).size })
    }

    @Test
    fun rangesMatchMacOsSchemaForFiveSampleKeys() {
        // Read the ranges from the macOS source, so a change on one side fails this test.
        val swift = Fixtures.file("config_backup_sample.ini").parentFile.parentFile.parentFile
            .resolve("macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift").readText()
        fun mac(key: String): String = Regex("""e\("$key", \.\w+, (\.[^"]*?), "[^"]*", "[^"]*", "[^"]*"\)""")
            .find(swift)?.groupValues?.get(1) ?: throw AssertionError("$key not found in ConfigSchema.swift")
        fun int(key: String) = ConfigSchema.entry(key)!!.kind as ConfigKind.Integer
        val samples = listOf("wake_interval_s", "chime_volume_pct", "mold_alert_limit_rh", "battery_offset_mv", "night_wake_interval_s")
        for (key in samples) {
            val k = int(key)
            val text = mac(key)
            val range = Regex("""min: (-?\d+), max: (-?\d+)""").find(text)!!.groupValues
            assertEquals("$key min", range[1].toInt(), k.min)
            assertEquals("$key max", range[2].toInt(), k.max)
            val off = Regex("""off: (-?\d+)""").find(text)?.groupValues?.get(1)?.toInt()
            assertEquals("$key off", off, k.off)
        }
        val tiles = ConfigSchema.entry("climate_alert_tiles")!!.kind as ConfigKind.BitMask
        assertEquals(11, tiles.bits)
        assertTrue(mac("climate_alert_tiles").contains("bitMask(bits: 11)"))
    }

    @Test
    fun bootDisplayModeAcceptsZeroToFiveWithoutThree() {
        for (ok in listOf("0", "1", "2", "4", "5")) assertNull("boot_display_mode=$ok", ConfigSchema.validate("boot_display_mode", ok))
        for (bad in listOf("3", "6", "-1", "x", "")) assertNotNull("boot_display_mode=$bad", ConfigSchema.validate("boot_display_mode", bad))
        assertEquals("0", ConfigSchema.entry("boot_display_mode")!!.defaultValue)
    }

    @Test
    fun rssiLowDbmAcceptsOffAndMinus100ToMinus70() {
        for (ok in listOf("0", "-100", "-85", "-70")) assertNull("rssi_low_dbm=$ok", ConfigSchema.validate("rssi_low_dbm", ok))
        for (bad in listOf("-101", "-69", "5", "x", "")) assertNotNull("rssi_low_dbm=$bad", ConfigSchema.validate("rssi_low_dbm", bad))
        assertEquals("0", ConfigSchema.entry("rssi_low_dbm")!!.defaultValue)
    }

    @Test
    fun timeZoneKeysAcceptTheirRange() {
        for (ok in listOf("-720", "0", "60", "345", "840")) assertNull("tz_offset_min=$ok", ConfigSchema.validate("tz_offset_min", ok))
        for (bad in listOf("-721", "841", "61", "-1", "7.5", "x", "")) assertNotNull("tz_offset_min=$bad", ConfigSchema.validate("tz_offset_min", bad))
        assertEquals("60", ConfigSchema.entry("tz_offset_min")!!.defaultValue)
        for (ok in listOf("0", "1")) assertNull("tz_eu_dst=$ok", ConfigSchema.validate("tz_eu_dst", ok))
        for (bad in listOf("2", "-1", "x", "")) assertNotNull("tz_eu_dst=$bad", ConfigSchema.validate("tz_eu_dst", bad))
        assertEquals("1", ConfigSchema.entry("tz_eu_dst")!!.defaultValue)
        for (ok in listOf("10", "120", "300")) assertNull("scan_interval_s=$ok", ConfigSchema.validate("scan_interval_s", ok))
        for (bad in listOf("9", "301", "12.5", "x", "")) assertNotNull("scan_interval_s=$bad", ConfigSchema.validate("scan_interval_s", bad))
        assertEquals("10", ConfigSchema.entry("scan_interval_s")!!.defaultValue)
    }

    @Test
    fun receptionLowPctAcceptsOffAndThirtyToEighty() {
        assertNull(ConfigSchema.validate("reception_low_pct", "0"))
        assertNull(ConfigSchema.validate("reception_low_pct", "30"))
        assertNull(ConfigSchema.validate("reception_low_pct", "80"))
        assertNotNull(ConfigSchema.validate("reception_low_pct", "29"))
        assertNotNull(ConfigSchema.validate("reception_low_pct", "81"))
        assertNotNull(ConfigSchema.validate("reception_low_pct", "x"))
        assertEquals("50", ConfigSchema.entry("reception_low_pct")!!.defaultValue)
    }

    @Test
    fun heatAlertDelayAcceptsOffAndOneToTwelve() {
        assertNull(ConfigSchema.validate("heat_alert_delay_h", "0"))
        assertNull(ConfigSchema.validate("heat_alert_delay_h", "1"))
        assertNull(ConfigSchema.validate("heat_alert_delay_h", "12"))
        assertNotNull(ConfigSchema.validate("heat_alert_delay_h", "13"))
        assertNotNull(ConfigSchema.validate("heat_alert_delay_h", "x"))
        assertEquals("0", ConfigSchema.entry("heat_alert_delay_h")!!.defaultValue)
        assertNull(ConfigSchema.validate("freeze_alert_delay_h", "0"))
        assertNull(ConfigSchema.validate("freeze_alert_delay_h", "12"))
        assertNotNull(ConfigSchema.validate("freeze_alert_delay_h", "13"))
        assertEquals("0", ConfigSchema.entry("freeze_alert_delay_h")!!.defaultValue)
    }

    @Test
    fun dryAlertDelayAcceptsOffAndOneToTwelve() {
        assertNull(ConfigSchema.validate("dry_alert_delay_h", "0"))
        assertNull(ConfigSchema.validate("dry_alert_delay_h", "1"))
        assertNull(ConfigSchema.validate("dry_alert_delay_h", "12"))
        assertNotNull(ConfigSchema.validate("dry_alert_delay_h", "13"))
        assertNotNull(ConfigSchema.validate("dry_alert_delay_h", "-1"))
        assertNotNull(ConfigSchema.validate("dry_alert_delay_h", "x"))
        assertEquals("0", ConfigSchema.entry("dry_alert_delay_h")!!.defaultValue)
    }

    @Test
    fun jumpLimitsAcceptOffAndTheirRanges() {
        for (ok in listOf("0", "3.0", "8.0", "20.0")) assertNull(ok, ConfigSchema.validate("jump_limit_c", ok))
        for (bad in listOf("2.9", "20.5", "x", "-1")) assertNotNull(bad, ConfigSchema.validate("jump_limit_c", bad))
        for (ok in listOf("0", "10", "25", "50")) assertNull(ok, ConfigSchema.validate("jump_limit_rh", ok))
        for (bad in listOf("9", "51", "1.5", "-1")) assertNotNull(bad, ConfigSchema.validate("jump_limit_rh", bad))
        assertEquals("8.0", ConfigSchema.entry("jump_limit_c")!!.defaultValue)
        assertEquals("25", ConfigSchema.entry("jump_limit_rh")!!.defaultValue)
    }

    @Test
    fun driftLimitsHaveNoOffValueAndTheirRanges() {
        for (ok in listOf("0.3", "0.5", "1.0", "2.0")) assertNull(ok, ConfigSchema.validate("drift_limit_c", ok))
        for (bad in listOf("0", "0.2", "2.1", "x", "-1")) assertNotNull(bad, ConfigSchema.validate("drift_limit_c", bad))
        for (ok in listOf("2.0", "3.0", "3.5", "10.0")) assertNull(ok, ConfigSchema.validate("drift_limit_rh", ok))
        for (bad in listOf("0", "1.9", "10.1", "x", "-1")) assertNotNull(bad, ConfigSchema.validate("drift_limit_rh", bad))
        assertEquals("0.5", ConfigSchema.entry("drift_limit_c")!!.defaultValue)
        assertEquals("3.0", ConfigSchema.entry("drift_limit_rh")!!.defaultValue)
    }

    @Test
    fun valueOutsideTheRangeGivesErrorTextAndNoCommand() {
        assertNotNull(ConfigSchema.validate("wake_interval_s", "29"))
        assertNull(ConfigSchema.validate("wake_interval_s", "30"))
        assertNotNull(ConfigSchema.validate("wake_interval_s", "901"))
        assertNotNull(ConfigSchema.validate("wake_interval_s", "abc"))
        assertEquals("Unknown key", ConfigSchema.validate("wifi_ssid", "x"))
        val plan = ConfigSchema.plan(mapOf("wake_interval_s" to "5000"), mapOf("wake_interval_s" to "60"))
        assertTrue(plan is ConfigPlan.Invalid)
        assertEquals("Allowed: 30 to 900", (plan as ConfigPlan.Invalid).problems["wake_interval_s"])
    }

    @Test
    fun oneInvalidValueRefusesTheWholeList() {
        val plan = ConfigSchema.plan(mapOf("wake_interval_s" to "120", "chime_volume_pct" to "101"), emptyMap())
        assertEquals(setOf("chime_volume_pct"), (plan as ConfigPlan.Invalid).problems.keys)
    }

    @Test
    fun unchangedValueGivesNoCommand() {
        val plan = ConfigSchema.plan(mapOf("wake_interval_s" to "060"), mapOf("wake_interval_s" to "60"))
        assertEquals(emptyList<String>(), (plan as ConfigPlan.Commands).commands)
    }

    @Test
    fun batchKeepsSchemaOrderAndPutsBleConsoleLast() {
        val current = emptyMap<String, String>()
        val edits = mapOf(
            "ble_console" to "2",
            "slot3_name" to "HALL",
            "wake_interval_s" to "120",
            "temp_offset_c" to "-1.0"
        )
        val plan = ConfigSchema.plan(edits, current) as ConfigPlan.Commands
        assertEquals(
            listOf("SET temp_offset_c=-1.0", "SET wake_interval_s=120", "SET slot3_name=HALL", "SET ble_console=2"),
            plan.commands
        )
        assertEquals("SET ble_console=2", plan.commands.last())
        // The input order of the changes does not matter.
        val shuffled = ConfigSchema.batch(plan.changes.reversed())
        assertEquals(plan.commands, shuffled)
    }

    @Test
    fun lineAbove40BytesIsRefusedBeforeTheSend() {
        // No valid schema value gives a line above 40 bytes, so the guard is defense in depth.
        assertFalse(ConfigKeys.isSendable("slot10_name", "A".repeat(30)))
        assertTrue(ConfigKeys.isSendable("slot10_name", "ABCDEFGHIJKL"))
        val sent = mutableListOf<String>()
        var result: ConfigRunResult? = null
        ConfigSchema.run(listOf("SET slot10_name=" + "A".repeat(30)),
            { line, cb -> sent.add(line); cb(if (line == "CONFIG") ConsoleReply.Frame(listOf("wake_interval_s=60")) else replyStatus("OK")) },
            { result = it })
        assertEquals(listOf("CONFIG"), sent)
        assertEquals("slot10_name", result!!.failureKey)
        assertTrue(result!!.failure!!.contains("40"))
        assertEquals(40, ConfigSchema.MAX_LINE_BYTES)
    }

    @Test
    fun firstErrReplyStopsTheBatchAndConfigStillFollows() {
        val sent = mutableListOf<String>()
        var result: ConfigRunResult? = null
        ConfigSchema.run(
            listOf("SET temp_offset_c=-1.0", "SET wake_interval_s=120", "SET ble_console=2"),
            { line, cb ->
                sent.add(line)
                cb(when (line) {
                    "SET wake_interval_s=120" -> replyStatus("ERR BAD_VALUE")
                    "CONFIG" -> ConsoleReply.Frame(listOf("wake_interval_s=60"))
                    else -> replyStatus("OK SET")
                })
            },
            { result = it })
        assertEquals(listOf("SET temp_offset_c=-1.0", "SET wake_interval_s=120", "CONFIG"), sent)
        assertEquals(listOf("temp_offset_c"), result!!.applied)
        assertEquals("wake_interval_s", result!!.failureKey)
        assertEquals("ERR BAD_VALUE", result!!.failure)
        assertFalse(result!!.ok)
        assertNotNull(result!!.config)
    }

    @Test
    fun errReadOnlyShowsAClearText() {
        var result: ConfigRunResult? = null
        ConfigSchema.run(listOf("SET wake_interval_s=120"),
            { line, cb -> cb(if (line == "CONFIG") ConsoleReply.Frame(listOf("ble_console=1")) else replyStatus("ERR READ_ONLY")) },
            { result = it })
        assertTrue(result!!.readOnly)
        assertTrue(result!!.summary.contains("ble_console"))
        assertEquals(ConfigSchema.READ_ONLY_TEXT, result!!.failure)
    }

    @Test
    fun successfulBatchSendsConfigAfterTheLastSet() {
        val sent = mutableListOf<String>()
        var result: ConfigRunResult? = null
        ConfigSchema.run(listOf("SET wake_interval_s=120"),
            { line, cb -> sent.add(line); cb(if (line == "CONFIG") ConsoleReply.Frame(listOf("wake_interval_s=120")) else replyStatus("OK SET wake_interval_s")) },
            { result = it })
        assertEquals(listOf("SET wake_interval_s=120", "CONFIG"), sent)
        assertTrue(result!!.ok)
        assertEquals("Übernommen: 1", result!!.summary)
    }

    @Test
    fun corruptReplyInTheMiddleStopsTheBatchAndMarksStateUnknown() {
        val sent = mutableListOf<String>()
        var result: ConfigRunResult? = null
        ConfigSchema.run(listOf("SET temp_offset_c=-1.0", "SET wake_interval_s=120"),
            { line, cb ->
                sent.add(line)
                cb(when (line) {
                    "SET temp_offset_c=-1.0" -> ConsoleReply.Corrupt(ReplyError.Timeout)
                    "CONFIG" -> ConsoleReply.Frame(listOf("wake_interval_s=60"))
                    else -> replyStatus("OK")
                })
            },
            { result = it })
        assertEquals(listOf("SET temp_offset_c=-1.0", "CONFIG"), sent)
        assertTrue(result!!.applied.isEmpty())
        assertTrue(result!!.failure!!.contains("unbekannt"))
        assertFalse(result!!.ok)
    }

    @Test
    fun failedConfigReadAfterTheBatchIsReported() {
        var result: ConfigRunResult? = null
        ConfigSchema.run(listOf("SET wake_interval_s=120"),
            { line, cb -> cb(if (line == "CONFIG") replyStatus("ERR NO_CARD") else replyStatus("OK")) },
            { result = it })
        assertEquals(listOf("wake_interval_s"), result!!.applied)
        assertNull(result!!.config)
        assertFalse(result!!.ok)
        assertTrue(result!!.summary.contains("CONFIG lesen fehlgeschlagen"))
    }

    @Test
    fun pureConfigReadHasAReadText() {
        var result: ConfigRunResult? = null
        ConfigSchema.run(emptyList(), { _, cb -> cb(ConsoleReply.Frame(listOf("wake_interval_s=60"))) }, { result = it })
        assertTrue(result!!.ok)
        assertEquals("CONFIG gelesen", result!!.summary)
    }

    private fun reasons(values: Map<String, String>) = ConfigSchema.warnings(values).map { it.reason }

    @Test
    fun warningRuleDoorIsOutdoor() {
        val noTiles = "climate_alert_tiles" to "0"
        assertEquals(listOf("DOOR_IS_OUTDOOR"), reasons(mapOf("door_ref_slot" to "3", "outdoor_slot" to "3", noTiles)))
        assertTrue(reasons(mapOf("door_ref_slot" to "0", "outdoor_slot" to "0", noTiles)).isEmpty())
        assertTrue(reasons(mapOf("door_ref_slot" to "2", "outdoor_slot" to "3", noTiles)).isEmpty())
    }

    @Test
    fun warningRuleWallWithoutOutdoor() {
        assertEquals(listOf("WALL_WITHOUT_OUTDOOR"), reasons(mapOf("wall_frsi_pct" to "70")))
        assertTrue(reasons(mapOf("wall_frsi_pct" to "70", "outdoor_slot" to "2", "climate_alert_tiles" to "0")).isEmpty())
        assertTrue(reasons(mapOf("wall_frsi_pct" to "0")).isEmpty())
    }

    @Test
    fun warningRuleNightShorter() {
        assertEquals(listOf("night_wake_interval_s"), ConfigSchema.warnings(mapOf("night_wake_interval_s" to "60", "wake_interval_s" to "120")).map { it.key })
        assertTrue(reasons(mapOf("night_wake_interval_s" to "120", "wake_interval_s" to "120")).isEmpty())
        assertTrue(reasons(mapOf("night_wake_interval_s" to "0", "wake_interval_s" to "120")).isEmpty())
        // wake_interval_s missing: the schema default 60 applies.
        assertTrue(reasons(mapOf("night_wake_interval_s" to "60")).isEmpty())
    }

    @Test
    fun warningRuleOutdoorAlerts() {
        // The default mask 2047 holds every tile, so an outdoor slot alone warns.
        assertEquals(listOf("OUTDOOR_ALERTS"), reasons(mapOf("outdoor_slot" to "3")))
        assertTrue(reasons(mapOf("outdoor_slot" to "3", "climate_alert_tiles" to "2039")).isEmpty()) // bit 3 cleared
        assertTrue(reasons(mapOf("outdoor_slot" to "0")).isEmpty())
        assertEquals(listOf("OUTDOOR_ALERTS"), reasons(mapOf("outdoor_slot" to "10", "climate_alert_tiles" to "1024")))
    }

    @Test
    fun warningsKeepFirmwareOrderAndSkipBadNumbers() {
        val all = reasons(mapOf("door_ref_slot" to "3", "outdoor_slot" to "3", "night_wake_interval_s" to "60", "wake_interval_s" to "120", "climate_alert_tiles" to "2047"))
        assertEquals(listOf("DOOR_IS_OUTDOOR", "NIGHT_SHORTER", "OUTDOOR_ALERTS"), all)
        assertTrue(reasons(mapOf("door_ref_slot" to "x", "outdoor_slot" to "x")).isEmpty())
        assertTrue(reasons(mapOf("outdoor_slot" to "3", "climate_alert_tiles" to "99999999999999999999")).isEmpty())
    }

    @Test
    fun warningsFollowTheEditsAndDoNotBlockThePlan() {
        val current = mapOf("outdoor_slot" to "3", "climate_alert_tiles" to "2039")
        assertTrue(ConfigSchema.warnings(current).isEmpty())
        val edits = mapOf("climate_alert_tiles" to "2047")
        assertEquals(listOf("OUTDOOR_ALERTS"), ConfigSchema.warnings(current + edits).map { it.reason })
        val plan = ConfigSchema.plan(edits, current)
        assertTrue(plan is ConfigPlan.Commands)
        assertEquals(listOf("SET climate_alert_tiles=2047"), (plan as ConfigPlan.Commands).commands)
    }

    @Test
    fun wholeNumbersWithZeroFractionCountLikeOnMacos() {
        assertEquals(listOf("DOOR_IS_OUTDOOR"), reasons(mapOf("door_ref_slot" to "3.0", "outdoor_slot" to "+3", "climate_alert_tiles" to "0")))
        assertTrue(reasons(mapOf("door_ref_slot" to "3.5", "outdoor_slot" to "3.5", "climate_alert_tiles" to "0")).isEmpty())
        assertTrue(reasons(mapOf("door_ref_slot" to " 3", "outdoor_slot" to "3", "climate_alert_tiles" to "0")).isEmpty())
    }
}
