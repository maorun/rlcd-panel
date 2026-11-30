package com.rlcdpanel.phone.protocol

/** Minimal long store, so [CalibrationAgeDue] runs in host unit tests (`SharedPreferences` in the app). */
interface AgeDuePrefs {
    fun getLong(key: String): Long?
    fun putLong(key: String, value: Long)
}

/** One `Calibrate <name>` notice that [CalibrationAgeDue.plan] wants to show. */
data class CalibrationAgeDueAlert(val sensor: Int, val message: String, val notificationId: Int)

/**
 * Due rule of the `Calibrate <name>` notice after a `CALIB AGE` read.
 *
 * A row is due when its day count is above [limitDays] (`calib_max_age_d`, default [CalibrationAgeRow.WARN_ABOVE_DAYS]; 0 is off), it has a date, [nameOf] gives a name
 * (an empty slot gives null) and the `STATUS` state of the sensor in [states] is `OK`, `STALE` or `BATLOW`. A sensor
 * without a state is not due. Each sensor is due at most once in [GATE_MS]. [plan] stores nothing: the caller calls
 * [markShown] after the notice went out, so a denied permission keeps the gate open. A stored stamp in the future
 * (the clock ran back) counts as expired. The clock is injected.
 */
class CalibrationAgeDue(private val prefs: AgeDuePrefs, private val clock: () -> Long) {

    fun plan(
        rows: List<CalibrationAgeRow>,
        states: Map<Int, String?>,
        nameOf: (CalibrationAgeRow) -> String?,
        limitDays: Int = CalibrationAgeRow.WARN_ABOVE_DAYS
    ): List<CalibrationAgeDueAlert> {
        val now = clock()
        val alerts = ArrayList<CalibrationAgeDueAlert>()
        for (row in rows) {
            if (row.date == null || !row.isOld(limitDays)) continue
            if (states[row.sensor] !in ACTIVE_STATES) continue
            val name = nameOf(row) ?: continue
            val last = prefs.getLong(KEY_PREFIX + row.sensor)
            if (last != null && now >= last && now - last < GATE_MS) continue
            alerts.add(CalibrationAgeDueAlert(row.sensor, message(name), notificationId(row.sensor)))
        }
        return alerts
    }

    /**
     * Shows each alert through [post] and starts the gate of an alert only when [post] returns true.
     * Returns true when at least one notice went out, so the caller vibrates once.
     */
    fun deliver(alerts: List<CalibrationAgeDueAlert>, post: (CalibrationAgeDueAlert) -> Boolean): Boolean {
        var shown = false
        for (alert in alerts) {
            if (post(alert)) {
                markShown(alert)
                shown = true
            }
        }
        return shown
    }

    /** Starts the 30 day gate of [alert]. Call it after the notice was shown. */
    fun markShown(alert: CalibrationAgeDueAlert) {
        prefs.putLong(KEY_PREFIX + alert.sensor, clock())
    }

    companion object {
        const val GATE_MS = 30L * 24 * 60 * 60 * 1000
        const val NOTIFICATION_ID_BASE = 2600
        const val PREFS_NAME = "rlcd_calibration_age_due"
        private const val KEY_PREFIX = "shown_ms_"
        private val ACTIVE_STATES = setOf("OK", "STALE", "BATLOW")

        /** Name of the sensor of [row]: the row name, else the tile name of the onboard sensor or of a slot with a fixed MAC. */
        fun sensorName(row: CalibrationAgeRow, config: PanelConfig): String? = when {
            row.name.isNotEmpty() -> row.name
            row.sensor == 0 -> config.tileName(0)
            config.slotMac(row.sensor) != null -> config.tileName(row.sensor)
            else -> null
        }

        fun message(name: String): String = "Calibrate $name"

        fun notificationId(sensor: Int): Int = NOTIFICATION_ID_BASE + sensor
    }
}
