package com.rlcdpanel.phone.service

import com.rlcdpanel.phone.protocol.CalibrationAgeRow
import com.rlcdpanel.phone.protocol.PanelConfig

/** Minimal long store, so [CalibrationAgeNotice] runs in host unit tests (`SharedPreferences` in the app). */
interface AgeNoticePrefs {
    fun getLong(key: String): Long?
    fun putLong(key: String, value: Long)
}

/** One notification that [CalibrationAgeNotice.plan] wants to post. */
data class CalibrationAgeAlert(val sensor: Int, val message: String, val notificationId: Int)

/**
 * Decides which `Calibrate <name>` notifications to post after a `CALIB AGE` read.
 *
 * A row counts when its day count is above [limitDays] (`calib_max_age_d`, default [CalibrationAgeRow.WARN_ABOVE_DAYS]; 0 gives no notice). A row without a date or without a
 * day count, and a row that [nameOf] maps to null (an empty slot), give no notice. Each sensor posts at most once in
 * [GATE_MS]. [plan] stores nothing: the caller calls [markPosted] only after the notification went out, so a denied
 * permission keeps the gate open. A stored stamp in the future (the phone clock ran back) counts as expired.
 * The clock is injected.
 */
class CalibrationAgeNotice(private val prefs: AgeNoticePrefs, private val clock: () -> Long) {

    fun plan(
        rows: List<CalibrationAgeRow>,
        nameOf: (CalibrationAgeRow) -> String?,
        limitDays: Int = CalibrationAgeRow.WARN_ABOVE_DAYS
    ): List<CalibrationAgeAlert> {
        val now = clock()
        val alerts = ArrayList<CalibrationAgeAlert>()
        for (row in rows) {
            if (row.date == null || !row.isOld(limitDays)) continue
            val name = nameOf(row) ?: continue
            val key = KEY_PREFIX + row.sensor
            val last = prefs.getLong(key)
            if (last != null && now >= last && now - last < GATE_MS) continue
            alerts.add(CalibrationAgeAlert(row.sensor, message(name), notificationId(row.sensor)))
        }
        return alerts
    }

    /** Starts the 30 day gate of [alert]. Call it after the notification was posted. */
    fun markPosted(alert: CalibrationAgeAlert) {
        prefs.putLong(KEY_PREFIX + alert.sensor, clock())
    }

    companion object {
        const val GATE_MS = 30L * 24 * 60 * 60 * 1000
        const val NOTIFICATION_ID_BASE = 2600
        const val PREFS_NAME = "rlcd_calibration_age_notice"
        private const val KEY_PREFIX = "notified_ms_"

        /**
         * Name of the sensor of [row]: the name of the row, else the tile name of the onboard sensor or of a slot with a
         * fixed MAC. An empty slot gives null, so it never gets a notice.
         */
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
