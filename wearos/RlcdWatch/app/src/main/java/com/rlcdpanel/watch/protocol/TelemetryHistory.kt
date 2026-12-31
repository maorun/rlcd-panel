package com.rlcdpanel.watch.protocol

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** One stored reading of a tile; a missing value is null. */
data class HistorySample(val atMillis: Long, val tempC: Double?, val rhPct: Double?)

/** Minimum and maximum of one local day; [dayStartMillis] is local midnight. */
data class DayRange(
    val dayStartMillis: Long,
    val tempMin: Double?,
    val tempMax: Double?,
    val rhMin: Double?,
    val rhMax: Double?
)

/** Pure rules of the seven-day telemetry history of one tile. */
object TelemetryHistory {
    /** One sample each 15 minutes. */
    const val SAMPLE_GAP_MILLIS: Long = 15L * 60L * 1000L
    const val KEEP_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L

    /** 2025-01-01 UTC. A clock before it is an unset clock, so its samples are not stored. */
    const val MIN_VALID_MILLIS: Long = 1_735_689_600_000L

    /**
     * Returns [samples] with [sample] added. Samples older than seven days and samples newer than
     * [sample] (the clock ran back) go away first. A sample less than 15 minutes after the newest
     * kept one is not added. A sample from an unset clock (before [MIN_VALID_MILLIS]) changes nothing.
     */
    fun add(samples: List<HistorySample>, sample: HistorySample): List<HistorySample> {
        if (sample.atMillis < MIN_VALID_MILLIS) return samples
        val kept = samples.filter { it.atMillis <= sample.atMillis && sample.atMillis - it.atMillis <= KEEP_MILLIS }
        val newest = kept.lastOrNull()
        if (newest != null && sample.atMillis - newest.atMillis < SAMPLE_GAP_MILLIS) {
            return kept
        }
        return kept + sample
    }

    /** Daily ranges, oldest day first, with days cut at local midnight of [zone]. */
    fun daily(samples: List<HistorySample>, zone: TimeZone): List<DayRange> {
        val groups = LinkedHashMap<Long, MutableList<HistorySample>>()
        for (s in samples.sortedBy { it.atMillis }) {
            groups.getOrPut(dayStart(s.atMillis, zone)) { mutableListOf() }.add(s)
        }
        return groups.map { (start, list) ->
            val t = list.mapNotNull { it.tempC }
            val h = list.mapNotNull { it.rhPct }
            DayRange(start, t.minOrNull(), t.maxOrNull(), h.minOrNull(), h.maxOrNull())
        }
    }

    private fun dayStart(millis: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone, Locale.ROOT)
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** `at,temp,rh;...`; a missing value is an empty field. */
    fun encode(samples: List<HistorySample>): String =
        samples.joinToString(";") { "${it.atMillis},${it.tempC ?: ""},${it.rhPct ?: ""}" }

    /** Inverse of [encode]; a bad entry is skipped. */
    fun decode(text: String?): List<HistorySample> {
        if (text.isNullOrEmpty()) return emptyList()
        return text.split(';').mapNotNull { entry ->
            val f = entry.split(',')
            if (f.size != 3) return@mapNotNull null
            val at = f[0].toLongOrNull() ?: return@mapNotNull null
            HistorySample(at, f[1].toDoubleOrNull(), f[2].toDoubleOrNull())
        }
    }
}

/** Local store of the seven-day history, one entry for each tile 0 to 10. */
class TelemetryHistoryStore(private val store: TelemetryCacheStore) {
    constructor(context: android.content.Context) : this(
        SharedPreferencesCacheStore(context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE))
    )

    fun read(tile: Int): List<HistorySample> = TelemetryHistory.decode(store.getString(key(tile)))

    /** Adds one reading of [tile]; writes only when the list changed. */
    fun record(tile: Int, atMillis: Long, tempC: Double?, rhPct: Double?) {
        if (tile !in 0 until TelemetryFrame.TOTAL_TILES || (tempC == null && rhPct == null)) return
        val old = read(tile)
        val updated = TelemetryHistory.add(old, HistorySample(atMillis, tempC, rhPct))
        if (updated != old) {
            store.put(mapOf(key(tile) to TelemetryHistory.encode(updated)), emptyMap(), emptyMap())
        }
    }

    /** Receive time of the newest frame with a known cell percentage, or null when none arrived. */
    fun lastKnownCellMillis(): Long? = store.getLong(CELL_KNOWN_KEY, 0L).takeIf { it > 0L }

    /** Records every tile of [frame] with a value, in one write. */
    fun record(frame: TelemetryFrame, atMillis: Long) {
        val writes = HashMap<String, String>()
        val longs = HashMap<String, Long>()
        if (frame.cellPercent != null && atMillis >= TelemetryHistory.MIN_VALID_MILLIS &&
            atMillis > store.getLong(CELL_KNOWN_KEY, 0L)
        ) {
            longs[CELL_KNOWN_KEY] = atMillis
        }
        frame.tiles.forEachIndexed { i, tile ->
            val index = frame.page * TelemetryFrame.TILES_PER_PAGE + i
            if (index !in 0 until TelemetryFrame.TOTAL_TILES || (tile.temperatureC == null && tile.humidityPct == null)) return@forEachIndexed
            val old = read(index)
            val updated = TelemetryHistory.add(old, HistorySample(atMillis, tile.temperatureC, tile.humidityPct))
            if (updated != old) writes[key(index)] = TelemetryHistory.encode(updated)
        }
        if (writes.isNotEmpty() || longs.isNotEmpty()) store.put(writes, longs, emptyMap())
    }

    private fun key(tile: Int) = "history7d_$tile"

    companion object {
        /** Own file, so a frame cache write does not rewrite the history. */
        const val PREFS_NAME = "rlcd_telemetry_history"
        private const val CELL_KNOWN_KEY = "cell_known_at"
    }
}
