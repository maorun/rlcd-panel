package com.rlcdpanel.phone.widget

import com.rlcdpanel.phone.TelemetrySnapshot
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.TelemetryFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClimateWidgetModelTest {

    private val receivedAt = 1_000_000L

    private fun fixtureHex(name: String): String {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "tests/fixtures/ble_telemetry_vectors.txt")
            if (candidate.isFile) {
                val line = candidate.readLines().map { it.trim() }
                    .first { it.isNotEmpty() && !it.startsWith("#") && it.substringBefore("|").trim() == name }
                return line.split("|").last().trim()
            }
            dir = dir.parentFile
        }
        error("Could not locate tests/fixtures/ble_telemetry_vectors.txt")
    }

    private fun snapshot(name: String, at: Long = receivedAt): TelemetrySnapshot {
        val hex = fixtureHex(name)
        val bytes = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return TelemetrySnapshot(TelemetryFrame.decode(bytes), rssi = -60, address = null, receivedAtMillis = at)
    }

    private val config = PanelConfig.parseText(
        """
        onboard_name=Panel
        slot1_mac=AA:BB:CC:DD:EE:01
        slot1_name=Living
        slot2_mac=AA:BB:CC:DD:EE:02
        slot2_name=Cellar
        """.trimIndent()
    )

    @Test
    fun fiveValidTilesGiveFourRowsAndAlertNames() {
        val state = ClimateWidgetModel.build(snapshot("five_tiles"), receivedAt + 60_000L, config)
        assertEquals(4, state.rows.size)
        assertEquals(listOf("Panel", "Living", "Cellar", "Slot 3"), state.rows.map { it.name })
        assertEquals("21.0°C", state.rows[0].temperature)
        assertEquals("45%", state.rows[0].humidity)
        assertEquals(listOf("HUMIDITY"), state.alertNames)
        assertEquals("1 min ago", state.ageText)
        assertNull(state.hint)
    }

    @Test
    fun tileWithoutValidBitInFreshFrameShowsLost() {
        val state = ClimateWidgetModel.build(snapshot("one_tile_onboard"), receivedAt, config)
        assertEquals(3, state.rows.size)
        assertTrue(state.rows[0].badges.isEmpty())
        assertEquals("Living", state.rows[1].name)
        assertEquals("LOST", state.rows[1].temperature)
        assertEquals("", state.rows[1].humidity)
        assertTrue(state.rows[1].badges.isEmpty())
    }

    @Test
    fun tileWithSetBitShowsValuesNotLost() {
        val state = ClimateWidgetModel.build(snapshot("five_tiles"), receivedAt, config)
        assertTrue(state.rows.none { it.temperature == "LOST" })
        assertTrue(state.rows.all { it.temperature.endsWith("°C") && it.humidity.endsWith("%") })
    }

    @Test
    fun staleFrameShowsNoLostMarker() {
        val state = ClimateWidgetModel.build(snapshot("one_tile_onboard"), receivedAt + 36 * 60_000L, config)
        assertTrue(state.isEmpty)
        assertTrue(state.rows.isEmpty())
        assertEquals("--", state.headline)
    }

    @Test
    fun unconfiguredEmptyTileGetsNoRow() {
        val state = ClimateWidgetModel.build(snapshot("one_tile_onboard"), receivedAt, PanelConfig())
        assertEquals(1, state.rows.size)
    }

    @Test
    fun emptyStoreShowsDashesAndHint() {
        val state = ClimateWidgetModel.build(null, receivedAt, config)
        assertTrue(state.isEmpty)
        assertEquals("--", state.headline)
        assertEquals("--", state.ageText)
        assertEquals("Open the app", state.hint)
    }

    @Test
    fun frameOf36MinutesShowsDashesAndHint() {
        val state = ClimateWidgetModel.build(snapshot("five_tiles"), receivedAt + 36 * 60_000L, config)
        assertTrue(state.isEmpty)
        assertEquals("Open the app", state.hint)
        val fresh = ClimateWidgetModel.build(snapshot("five_tiles"), receivedAt + 35 * 60_000L, config)
        assertFalse(fresh.isEmpty)
    }

    @Test
    fun sensorBatteryAlertGivesBatLowBadgeForSlotsOnly() {
        // Vector two_tiles has the FREEZER alert, so use extremes_hot_wet (all bits set) for the battery bit.
        val state = ClimateWidgetModel.build(snapshot("extremes_hot_wet"), receivedAt, config)
        assertTrue(state.rows[0].badges.isEmpty())
        assertEquals(listOf(ClimateWidgetModel.BADGE_BAT_LOW), state.rows[1].badges)
        assertTrue(state.alertNames.contains("SENSOR BATTERY"))
    }

    @Test
    fun sameSequenceRequestsNoUpdate() {
        val frame = snapshot("five_tiles").frame
        val key = ClimateWidgetModel.updateKey(frame)
        assertTrue(ClimateWidgetModel.shouldRequestUpdate(null, frame))
        assertFalse(ClimateWidgetModel.shouldRequestUpdate(key, frame))
        assertTrue(ClimateWidgetModel.shouldRequestUpdate(key + 1, frame))
        // The same sequence number on page 1 is a new frame.
        assertTrue(ClimateWidgetModel.shouldRequestUpdate(key, frame.copy(page = 1)))
    }

    @Test
    fun storedSnapshotRoundTrips() {
        val snap = snapshot("five_tiles")
        val decoded = WidgetSnapshotStore.decode(WidgetSnapshotStore.encode(snap))
        assertNotNull(decoded)
        assertEquals(snap.frame.sequence, decoded!!.frame.sequence)
        assertEquals(snap.frame.tiles, decoded.frame.tiles)
        assertEquals(snap.frame.alerts, decoded.frame.alerts)
        assertEquals(snap.receivedAtMillis, decoded.receivedAtMillis)
        val eleven = snap.copy(frame = snap.frame.copy(tiles = snap.frame.tiles + List(5) { snap.frame.tiles[0] }))
        assertEquals(11, WidgetSnapshotStore.decode(WidgetSnapshotStore.encode(eleven))!!.frame.tiles.size)
        val seven = snap.copy(frame = snap.frame.copy(tiles = snap.frame.tiles + snap.frame.tiles[0]))
        assertNull(WidgetSnapshotStore.decode(WidgetSnapshotStore.encode(seven)))
        assertNull(WidgetSnapshotStore.decode("garbage"))
        assertNull(WidgetSnapshotStore.decode("1;50;0;1000;-"))
        assertNull(WidgetSnapshotStore.decode("1;50;0;1000;NaN,5|-|-|-|-|-"))
        assertNull(WidgetSnapshotStore.decode(null))
    }

    // Battery forecast line (same rules as the Wear OS tile).
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun line(forecast: WidgetSnapshotStore.Forecast?) = ClimateWidgetModel.batteryLine(forecast, config, now)

    @Test
    fun forecastIn10DaysShowsLine() {
        val date = com.rlcdpanel.phone.protocol.PanelClock.format(now + 10 * day)!!.substring(0, 10)
        assertEquals("Battery: Living $date", line(WidgetSnapshotStore.Forecast(1, now + 10 * day)))
    }

    @Test
    fun forecastIn40DaysShowsNoLine() {
        assertNull(line(WidgetSnapshotStore.Forecast(1, now + 40 * day)))
        assertNotNull(line(WidgetSnapshotStore.Forecast(1, now + 30 * day)))
        assertNull(line(WidgetSnapshotStore.Forecast(1, now - 5 * day)))
        assertNull(line(WidgetSnapshotStore.Forecast(1, now + 31 * day)))
        assertNotNull(line(WidgetSnapshotStore.Forecast(1, now - day)))
        assertNull(line(WidgetSnapshotStore.Forecast(1, now - 2 * day)))
    }

    @Test
    fun missingForecastShowsNoLine() {
        assertNull(line(null))
        val state = ClimateWidgetModel.build(snapshot("five_tiles"), receivedAt, config)
        assertNull(state.batteryLine)
    }

    @Test
    fun buildCarriesForecastLine() {
        val forecast = WidgetSnapshotStore.Forecast(1, now + 10 * day)
        val state = ClimateWidgetModel.build(snapshot("five_tiles", at = now), now, config, forecast)
        assertTrue(state.batteryLine!!.startsWith("Battery: Living "))
    }

    @Test
    fun oldStoreWithoutForecastDecodesToNull() {
        assertNull(WidgetSnapshotStore.decodeForecast(null))
        assertNull(WidgetSnapshotStore.decodeForecast(""))
        assertNull(WidgetSnapshotStore.decodeForecast("0;5"))
        assertNull(WidgetSnapshotStore.decodeForecast("x;5"))
    }

    @Test
    fun forecastRoundTrip() {
        val forecast = WidgetSnapshotStore.Forecast(3, 1_800_864_000_000L)
        assertEquals(forecast, WidgetSnapshotStore.decodeForecast(WidgetSnapshotStore.encodeForecast(forecast)))
    }

    // Calibration due line (same rules as the Wear OS tile).
    private fun ageRow(sensor: Int, days: Int?) =
        com.rlcdpanel.phone.protocol.CalibrationAgeRow(sensor, "", if (days == null) null else "2026-01-01", days)

    @Test
    fun oldestDueSensorGivesLine() {
        val rows = listOf(ageRow(0, 400), ageRow(1, 700), ageRow(2, 100))
        val due = ClimateWidgetModel.oldestCalibrationDue(rows, 365, now)
        assertEquals(WidgetSnapshotStore.CalibrationDue(1, 700, now), due)
        assertEquals("Calibrate: Living", ClimateWidgetModel.calibrationLine(due, config, now))
    }

    @Test
    fun tieGoesToTheLowestSensor() {
        val rows = listOf(ageRow(1, 500), ageRow(3, 500))
        assertEquals(1, ClimateWidgetModel.oldestCalibrationDue(rows, 365, now)!!.sensor)
    }

    @Test
    fun noDueSensorGivesNoLine() {
        val rows = listOf(ageRow(0, 365), ageRow(1, 10), ageRow(2, null))
        val due = ClimateWidgetModel.oldestCalibrationDue(rows, 365, now)
        assertNull(due)
        assertNull(ClimateWidgetModel.calibrationLine(due, config, now))
    }

    @Test
    fun limitZeroGivesNoDueEntry() {
        assertNull(ClimateWidgetModel.oldestCalibrationDue(listOf(ageRow(0, 5000)), 0, now))
    }

    @Test
    fun missingAndOldEntryGiveNoLine() {
        assertNull(ClimateWidgetModel.calibrationLine(null, config, now))
        val due = WidgetSnapshotStore.CalibrationDue(1, 400, now)
        assertEquals("Calibrate: Living", ClimateWidgetModel.calibrationLine(due, config, now + 7 * day))
        assertNull(ClimateWidgetModel.calibrationLine(due, config, now + 7 * day + 1))
        assertNull(ClimateWidgetModel.calibrationLine(due, config, now - 1))
        assertNull(ClimateWidgetModel.build(snapshot("five_tiles", at = now), now, config).calibrationLine)
    }

    @Test
    fun buildCarriesCalibrationLine() {
        val due = WidgetSnapshotStore.CalibrationDue(2, 400, now)
        val state = ClimateWidgetModel.build(snapshot("five_tiles", at = now), now, config, null, due)
        assertEquals("Calibrate: Cellar", state.calibrationLine)
    }

    @Test
    fun calibrationDueRoundTripAndOldStore() {
        val due = WidgetSnapshotStore.CalibrationDue(3, 500, now)
        assertEquals(due, WidgetSnapshotStore.decodeCalibrationDue(WidgetSnapshotStore.encodeCalibrationDue(due)))
        assertNull(WidgetSnapshotStore.decodeCalibrationDue(null))
        assertNull(WidgetSnapshotStore.decodeCalibrationDue(""))
        assertNull(WidgetSnapshotStore.decodeCalibrationDue("3;500"))
        assertNull(WidgetSnapshotStore.decodeCalibrationDue("11;500;1"))
        assertNull(WidgetSnapshotStore.decodeCalibrationDue("x;500;1"))
    }
}
