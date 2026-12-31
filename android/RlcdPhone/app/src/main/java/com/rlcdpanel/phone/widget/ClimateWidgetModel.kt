package com.rlcdpanel.phone.widget

import com.rlcdpanel.phone.TelemetrySnapshot
import com.rlcdpanel.phone.protocol.AlertMask
import com.rlcdpanel.phone.protocol.CalibrationAgeRow
import com.rlcdpanel.phone.protocol.PanelClock
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.TelemetryFrame
import java.util.Locale

/** One row of the home screen widget. */
data class WidgetRow(
    val name: String,
    val temperature: String,
    val humidity: String,
    val badges: List<String>
)

/** Text of the widget for one moment. [isEmpty] is true when the widget shows [ClimateWidgetModel.EMPTY_VALUE]. */
data class WidgetState(
    val headline: String,
    val rows: List<WidgetRow>,
    val alertNames: List<String>,
    val ageText: String,
    val hint: String?,
    /** `Battery: <name> <date>` or null. */
    val batteryLine: String? = null,
    /** `Calibrate: <name>` or null. */
    val calibrationLine: String? = null
) {
    val isEmpty: Boolean get() = rows.isEmpty()
}

/** Builds the text of the home screen widget. Pure code: no Android classes, no BLE scan, no network. */
object ClimateWidgetModel {
    const val MAX_AGE_MS: Long = 35 * 60_000L
    const val MAX_ROWS = 4
    const val EMPTY_VALUE = "--"
    const val OPEN_HINT = "Open the app"
    /** Shown for a room whose tile bit is clear in a fresh frame; `--` stays for a stale frame or no frame. */
    const val LOST_VALUE = "LOST"
    const val BADGE_BAT_LOW = "BAT LOW"

    /** The forecast line shows a date at most this many days ahead. */
    const val FORECAST_WINDOW_DAYS = 30L
    private const val DAY_MS = 86_400_000L

    /**
     * `Battery: <name> <date>` (date `YYYY-MM-DD`, panel time) when the date is at most 30 days ahead. A date more
     * than 1 day in the past counts as old. Null for a missing forecast (same rules as the Wear OS tile).
     */
    fun batteryLine(forecast: WidgetSnapshotStore.Forecast?, config: PanelConfig, nowMs: Long): String? {
        if (forecast == null) return null
        val ahead = forecast.dateMillis - nowMs
        if (ahead < -DAY_MS || ahead > FORECAST_WINDOW_DAYS * DAY_MS) return null
        val date = PanelClock.format(forecast.dateMillis)?.substring(0, 10) ?: return null
        return "Battery: ${config.tileName(forecast.slot)} $date"
    }

    /** A `CALIB AGE` entry older than 7 days gives no line (same cutoff as the Wear OS tile). */
    const val CALIBRATION_MAX_AGE_MS: Long = 7 * DAY_MS

    /**
     * `Calibrate: <name>` for the oldest due sensor of the last `CALIB AGE` reply. Null for no entry (no reply, no due
     * sensor, limit 0) and for an entry older than 7 days or dated in the future (same rules as the Wear OS tile).
     */
    fun calibrationLine(due: WidgetSnapshotStore.CalibrationDue?, config: PanelConfig, nowMs: Long): String? {
        if (due == null) return null
        val age = nowMs - due.readAtMillis
        if (age < 0 || age > CALIBRATION_MAX_AGE_MS) return null
        return "Calibrate: ${config.tileName(due.sensor)}"
    }

    /**
     * The row with the most days above [limitDays] (the lowest sensor wins a tie). A row needs a date and a day count.
     * Null for no due row and for limit 0 (off).
     */
    fun oldestCalibrationDue(rows: List<CalibrationAgeRow>, limitDays: Int, nowMs: Long): WidgetSnapshotStore.CalibrationDue? {
        var best: CalibrationAgeRow? = null
        for (row in rows) {
            if (row.date == null || !row.isOld(limitDays)) continue
            if (best == null || (row.days ?: 0) > (best.days ?: 0)) best = row
        }
        val row = best ?: return null
        val days = row.days ?: return null
        return WidgetSnapshotStore.CalibrationDue(row.sensor, days, nowMs)
    }

    private val EMPTY = WidgetState(EMPTY_VALUE, emptyList(), emptyList(), EMPTY_VALUE, OPEN_HINT)

    /**
     * Rows for the onboard tile, each tile with a reading and each configured slot (fixed MAC or name), first
     * four only. A configured tile without its valid bit in a fresh frame shows `LOST`. An empty store
     * and a frame older than [MAX_AGE_MS] give the empty state.
     */
    fun build(
        snapshot: TelemetrySnapshot?,
        nowMs: Long,
        config: PanelConfig,
        forecast: WidgetSnapshotStore.Forecast? = null,
        calibrationDue: WidgetSnapshotStore.CalibrationDue? = null
    ): WidgetState {
        if (snapshot == null) return EMPTY
        val ageMs = (nowMs - snapshot.receivedAtMillis).coerceAtLeast(0L)
        if (ageMs > MAX_AGE_MS) return EMPTY

        val frame = snapshot.frame
        val batteryAlert = frame.alerts.contains(AlertMask.SENSOR_BATTERY)
        val rows = ArrayList<WidgetRow>(MAX_ROWS)
        for (index in frame.tiles.indices) {
            if (rows.size >= MAX_ROWS) break
            val tile = frame.tiles[index]
            val tempC = tile.temperatureC
            val rhPct = tile.humidityPct
            val valid = tempC != null && rhPct != null
            val configured = index > 0 && (config.slotMac(index) != null || config.slotName(index) != null)
            if (index != 0 && !valid && !configured) continue
            val badges = ArrayList<String>(2)
            if (valid && batteryAlert && index != 0) badges.add(BADGE_BAT_LOW)
            rows.add(
                WidgetRow(
                    name = config.tileName(index),
                    temperature = if (tempC != null && rhPct != null) String.format(Locale.US, "%.1f°C", tempC) else if (index > 0) LOST_VALUE else EMPTY_VALUE,
                    humidity = if (tempC != null && rhPct != null) String.format(Locale.US, "%.0f%%", rhPct) else if (index > 0) "" else EMPTY_VALUE,
                    badges = badges
                )
            )
        }
        return WidgetState(
            headline = "RLCD Panel",
            rows = rows,
            alertNames = frame.alerts.names,
            ageText = ageText(ageMs),
            hint = null,
            batteryLine = batteryLine(forecast, config, nowMs),
            calibrationLine = calibrationLine(calibrationDue, config, nowMs)
        )
    }

    fun ageText(ageMs: Long): String {
        val minutes = ageMs / 60_000L
        return if (minutes < 1) "now" else "$minutes min ago"
    }

    /** Key of a frame for the update check: sequence number and page (page 1 can repeat the sequence of page 0). */
    fun updateKey(frame: TelemetryFrame): Int = frame.sequence or (frame.page shl 8)

    /** True for a frame with a sequence number that the last widget update did not show. */
    fun shouldRequestUpdate(lastKey: Int?, frame: TelemetryFrame): Boolean = lastKey != updateKey(frame)
}
