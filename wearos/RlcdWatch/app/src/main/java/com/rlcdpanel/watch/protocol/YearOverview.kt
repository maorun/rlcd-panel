package com.rlcdpanel.watch.protocol

import java.util.Locale

/** One month of one sensor. A month without rows is a gap: [days] is 0 and every value is null. */
data class MonthSummary(
    /** 1 to 12. */
    val month: Int,
    /** Number of days with a row. */
    val days: Int,
    val temperatureMinC: Double?,
    val temperatureMaxC: Double?,
    /** Sum of the mold hours; null when no row holds a value. */
    val moldHours: Int?,
    /** Sum of the heat hours; null when no row holds a value (a `daily_v5` or `daily_v6` row has none). */
    val heatHours: Int?
) {
    val isGap: Boolean get() = days == 0
}

/** Year overview of the days screen: a local store of the `DAYS` rows and the monthly figures of one sensor. */
object YearOverview {
    /** Upper bound of the stored days (about two years); the oldest days go first. */
    const val MAX_DAYS = 800
    const val EMPTY = "--"

    /**
     * [stored] and [received] joined by date; a date in both takes the row of [received], a repeated date in one list takes the last row.
     * A value that the newer row lacks (a `daily_v5` or `daily_v6` row has no heat or dry hours) stays from the older row.
     * A `daily_v7` row that leaves heat empty on purpose (limit 0) also keeps the older hours; this effect is rare and accepted. Oldest first.
     */
    fun merge(stored: List<DaysRow>, received: List<DaysRow>): List<DaysRow> {
        val byDate = sortedMapOf<String, DaysRow>()
        for (row in stored + received) byDate[row.date] = byDate[row.date]?.let { keepMissing(it, row) } ?: row
        return byDate.values.toList().takeLast(MAX_DAYS)
    }

    private fun keepMissing(old: DaysRow, new: DaysRow): DaysRow =
        new.copy(sensors = new.sensors.mapIndexed { i, v ->
            v.copy(dryHours = v.dryHours ?: old.sensors[i].dryHours, heatHours = v.heatHours ?: old.sensors[i].heatHours)
        })

    /** Years that hold a value of at least one sensor, newest first. */
    fun years(rows: List<DaysRow>): List<Int> =
        rows.filter { r -> r.sensors.any { !it.isEmpty } }
            .mapNotNull { it.date.take(4).toIntOrNull() }
            .distinct()
            .sortedDescending()

    /** The 12 months of [year] for [sensor] (0 onboard, 1 to 10 slots). The newest row of a date wins. */
    fun months(rows: List<DaysRow>, sensor: Int, year: Int): List<MonthSummary> {
        val unique = merge(emptyList(), rows).filter { it.date.take(4).toIntOrNull() == year }
        return (1..12).map { m ->
            val values = unique
                .filter { it.date.substring(5, 7).toIntOrNull() == m }
                .map { it.sensors[sensor] }
                .filter { !it.isEmpty }
            val temps = values.filter { it.temperatureMinC != null && it.temperatureMaxC != null }
            val mold = values.mapNotNull { it.moldHours }
            val heat = values.mapNotNull { it.heatHours }
            MonthSummary(
                month = m,
                days = values.size,
                temperatureMinC = temps.minOfOrNull { it.temperatureMinC!! },
                temperatureMaxC = temps.maxOfOrNull { it.temperatureMaxC!! },
                moldHours = if (mold.isEmpty()) null else mold.sum(),
                heatHours = if (heat.isEmpty()) null else heat.sum()
            )
        }
    }

    /** `<N> h`, or `--` without a value. */
    fun hoursText(hours: Int?): String = hours?.let { "$it h" } ?: EMPTY

    /** `<min> bis <max> °C`, or `--` for a month without a temperature. */
    fun rangeText(month: MonthSummary): String {
        val lo = month.temperatureMinC ?: return EMPTY
        val hi = month.temperatureMaxC ?: return EMPTY
        return String.format(Locale.ROOT, "%.1f bis %.1f °C", lo, hi)
    }

    private fun number(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f", it) } ?: ""

    /** The rows as a `DAYS` reply of the `daily_v7` layout (mean columns empty), for the local store. */
    fun encode(rows: List<DaysRow>): List<String> {
        val lines = rows.map { r ->
            val c = MutableList(DaysReply.COLUMNS) { "" }
            c[0] = r.date
            r.sensors.forEachIndexed { s, v ->
                val col = 1 + 6 * s
                c[col] = number(v.temperatureMinC); c[col + 1] = number(v.temperatureMaxC)
                c[col + 3] = number(v.humidityMinPct); c[col + 4] = number(v.humidityMaxPct)
                c[DaysReply.COLUMNS_V5 - 11 + s] = v.moldHours?.toString() ?: ""
                c[DaysReply.COLUMNS_V5 + s] = v.dryHours?.toString() ?: ""
                c[DaysReply.COLUMNS_V6 + s] = v.heatHours?.toString() ?: ""
            }
            val n = 1 + 6 * DaysReply.SENSOR_COUNT
            c[n] = r.noise.minDb?.toString() ?: ""; c[n + 1] = r.noise.maxDb?.toString() ?: ""
            c[n + 2] = r.noise.peakDb?.toString() ?: ""; c[n + 3] = r.noise.peakHour?.toString() ?: ""
            c[n + 4] = r.noise.eventsSum?.toString() ?: ""
            c.joinToString(",")
        }
        return listOf("BEGIN DAYS ${rows.size}", DaysReply.HEADER) + lines
    }

    /** Rows of a stored text. A bad row is skipped, a bad header gives no rows. */
    fun decode(lines: List<String>): List<DaysRow> {
        if (lines.size < 2 || lines[1] != DaysReply.HEADER) return emptyList()
        return lines.drop(2).mapNotNull { line ->
            try {
                DaysReply.parse(listOf("BEGIN DAYS 1", DaysReply.HEADER, line)).single()
            } catch (e: ParseException) {
                null
            }
        }
    }
}
