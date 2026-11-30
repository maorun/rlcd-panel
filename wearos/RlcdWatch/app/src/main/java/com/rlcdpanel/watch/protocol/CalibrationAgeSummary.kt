package com.rlcdpanel.watch.protocol

/** One line for the sensor health screen: the oldest calibration of all rows of the last `CALIB AGE` read. */
object CalibrationAgeSummary {
    /**
     * Name of the sensor of [row]: the name of the row, else the tile name of the onboard sensor or of a slot with a
     * fixed MAC. An empty slot gives null. The phone app uses the same rule.
     */
    fun sensorName(row: CalibrationAgeRow, config: PanelConfig): String? = when {
        row.name.isNotEmpty() -> row.name
        row.sensor == 0 -> config.tileName(0)
        config.slotMac(row.sensor) != null -> config.tileName(row.sensor)
        else -> null
    }

    /**
     * `Oldest calibration: <name> <N> d`, with a warning sign above [limitDays] days (`calib_max_age_d`, 0 is off). A row without a date, without a day
     * count or without a name ([nameOf] returns null for an empty slot) does not count. The first row wins a tie. Null without a usable row.
     */
    fun oldestLine(
        rows: List<CalibrationAgeRow>?,
        nameOf: (CalibrationAgeRow) -> String?,
        limitDays: Int = CalibrationAgeRow.WARN_ABOVE_DAYS
    ): String? {
        val oldest = rows.orEmpty()
            .filter { it.date != null && it.days != null && nameOf(it) != null }
            .maxByOrNull { it.days ?: 0 } ?: return null
        return "Oldest calibration: ${nameOf(oldest)} ${oldest.days} d" + if (oldest.isOld(limitDays)) " ⚠" else ""
    }
}
