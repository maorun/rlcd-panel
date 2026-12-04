package com.rlcdpanel.watch.protocol

import android.content.Context
import android.content.SharedPreferences

/**
 * Minimal key-value storage behind [TelemetryCache], so host tests need no Android runtime.
 */
interface TelemetryCacheStore {
    fun getString(key: String): String?
    fun getLong(key: String, default: Long): Long
    fun getInt(key: String, default: Int): Int
    fun put(strings: Map<String, String>, longs: Map<String, Long>, ints: Map<String, Int>)
}

class SharedPreferencesCacheStore(private val prefs: SharedPreferences) : TelemetryCacheStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)
    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun put(strings: Map<String, String>, longs: Map<String, Long>, ints: Map<String, Int>) {
        val editor = prefs.edit()
        strings.forEach { (key, value) -> editor.putString(key, value) }
        longs.forEach { (key, value) -> editor.putLong(key, value) }
        ints.forEach { (key, value) -> editor.putInt(key, value) }
        editor.apply()
    }
}

/**
 * Last valid telemetry frame of one page, decoded from the cached payload bytes.
 */
data class CachedTelemetry(
    val frame: TelemetryFrame,
    val receivedAtMillis: Long
) {
    /** True when the frame is older than [TelemetryCache.MAX_AGE_MILLIS] (35 minutes). */
    fun isStale(nowMillis: Long): Boolean =
        nowMillis < receivedAtMillis || ageMillis(nowMillis) > TelemetryCache.MAX_AGE_MILLIS

    fun ageMillis(nowMillis: Long): Long = (nowMillis - receivedAtMillis).coerceAtLeast(0L)
}

/** Last Open-Meteo reading that [com.rlcdpanel.watch.MainActivity] fetched. */
data class CachedMeteo(val tempC: Double, val rhPct: Double, val atMillis: Long) {
    /** True when the reading is older than [CachedOutdoor.MAX_METEO_AGE_MILLIS] or dated in the future. */
    fun isStale(nowMillis: Long): Boolean =
        nowMillis < atMillis || nowMillis - atMillis > CachedOutdoor.MAX_METEO_AGE_MILLIS
}

/**
 * Outdoor source of the ventilation advice as the app chose it: [slotIndex] is the tile index of a
 * sensor slot, null selects Open-Meteo with its last reading [meteo].
 */
data class CachedOutdoor(val slotIndex: Int?, val meteo: CachedMeteo?) {
    companion object {
        /** An Open-Meteo reading older than 1 hour gives no advice. */
        const val MAX_METEO_AGE_MILLIS: Long = 60L * 60L * 1000L
    }
}

/** Next battery change of one sensor: [slotIndex] is the tile index (1 to 10), [dateMillis] the forecast date. */
data class CachedBatteryForecast(val slotIndex: Int, val dateMillis: Long)

/** `cal=` mask of the newest `STATUS` read (bit 0 onboard, bits 1 to 10 slots) and its receive time. */
data class CachedCalibrationDue(val mask: Int, val atMillis: Long) {
    /** True when the mask is older than [TelemetryCache.CALIBRATION_MAX_AGE_MILLIS] (7 days) or dated in the future. */
    fun isStale(nowMillis: Long): Boolean =
        nowMillis < atMillis || nowMillis - atMillis > TelemetryCache.CALIBRATION_MAX_AGE_MILLIS
}

/**
 * Cache of the last valid telemetry payload (hex text) and its receive time, one entry for each
 * telemetry page, plus the focused room index. The Wear OS tile reads it and does not scan BLE.
 */
class TelemetryCache(private val store: TelemetryCacheStore) {

    constructor(context: Context) : this(
        SharedPreferencesCacheStore(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    )

    /**
     * Stores [payload] (24 bytes, as `ScanRecord` delivers it) with its receive time.
     * Returns false and keeps the old entry when the payload does not decode.
     */
    fun save(payload: ByteArray, receivedAtMillis: Long): Boolean {
        val frame = try {
            TelemetryFrame.decodePayload(payload)
        } catch (_: TelemetryException) {
            return false
        }
        store.put(
            strings = mapOf(payloadKey(frame.page) to toHex(payload)),
            longs = mapOf(receivedKey(frame.page) to receivedAtMillis),
            ints = emptyMap()
        )
        return true
    }

    /**
     * Cached entry of [page], or null for an empty cache, a bad hex text or a payload that fails
     * the length, version or CRC-8 check.
     */
    fun read(page: Int = 0): CachedTelemetry? {
        val hex = store.getString(payloadKey(page)) ?: return null
        val receivedAt = store.getLong(receivedKey(page), NO_TIME)
        if (receivedAt == NO_TIME) {
            return null
        }
        val payload = fromHex(hex) ?: return null
        val frame = try {
            TelemetryFrame.decodePayload(payload)
        } catch (_: TelemetryException) {
            return null
        }
        if (frame.page != page) {
            return null
        }
        return CachedTelemetry(frame, receivedAt)
    }

    fun saveFocusedRoom(index: Int) {
        store.put(emptyMap(), emptyMap(), mapOf(KEY_FOCUS to index))
    }

    fun focusedRoom(): Int =
        store.getInt(KEY_FOCUS, 0).coerceIn(0, TelemetryFrame.TOTAL_TILES - 1)

    /** Stores the sensor slot (tile index) as manual outdoor source of the ventilation advice. */
    fun saveOutdoorSlot(tileIndex: Int) {
        store.put(emptyMap(), emptyMap(), mapOf(KEY_OUTDOOR_SLOT to tileIndex, KEY_OUTDOOR_MANUAL to 1))
    }

    /** Selects Open-Meteo as manual outdoor source; the last reading stays stored. */
    fun saveOutdoorOpenMeteo() {
        store.put(emptyMap(), emptyMap(), mapOf(KEY_OUTDOOR_SLOT to NO_SLOT, KEY_OUTDOOR_MANUAL to 1))
    }

    /**
     * Stores the `outdoor_slot` of the panel config (0 is off, else 1 to 10) as default outdoor source. A value that
     * differs from the stored one drops a manual choice. Returns true when the stored value changed.
     */
    fun saveConfiguredOutdoorSlot(slot: Int): Boolean {
        val value = if (slot in 1 until TelemetryFrame.TOTAL_TILES) slot else NO_SLOT
        val previous = store.getInt(KEY_OUTDOOR_CONFIGURED, UNSET)
        if (previous == value) {
            return false
        }
        // The first value after an app update keeps a stored manual choice; a later change drops it.
        val ints = if (previous == UNSET) mapOf(KEY_OUTDOOR_CONFIGURED to value)
        else mapOf(KEY_OUTDOOR_CONFIGURED to value, KEY_OUTDOOR_MANUAL to 0)
        store.put(emptyMap(), emptyMap(), ints)
        return true
    }

    fun saveOpenMeteoReading(tempC: Double, rhPct: Double, atMillis: Long) {
        store.put(
            strings = mapOf(KEY_METEO_TEMP to tempC.toString(), KEY_METEO_RH to rhPct.toString()),
            longs = mapOf(KEY_METEO_AT to atMillis),
            ints = emptyMap()
        )
    }

    /**
     * Outdoor source and last Open-Meteo reading; a missing or bad reading gives a null `meteo`. A manual choice
     * wins (an entry from before the manual flag counts as manual); else the configured `outdoor_slot`; no slot
     * selects Open-Meteo.
     */
    fun readOutdoor(): CachedOutdoor {
        val manualFlag = store.getInt(KEY_OUTDOOR_MANUAL, UNSET)
        val manual = manualFlag == 1 || (manualFlag == UNSET && store.getInt(KEY_OUTDOOR_SLOT, UNSET) != UNSET)
        val raw = if (manual) store.getInt(KEY_OUTDOOR_SLOT, NO_SLOT) else store.getInt(KEY_OUTDOOR_CONFIGURED, NO_SLOT)
        val slot = raw.takeIf { it in 0 until TelemetryFrame.TOTAL_TILES }
        val temp = store.getString(KEY_METEO_TEMP)?.toDoubleOrNull()
        val rh = store.getString(KEY_METEO_RH)?.toDoubleOrNull()
        val at = store.getLong(KEY_METEO_AT, NO_TIME)
        val meteo = if (temp != null && rh != null && at != NO_TIME) CachedMeteo(temp, rh, at) else null
        return CachedOutdoor(slot, meteo)
    }

    /**
     * Stores the `outdoor_slot` of [config] as default outdoor source, for the tile and the complication that
     * run without the activity. An empty config changes nothing. Returns true when the stored value changed.
     */
    fun syncConfiguredOutdoor(config: PanelConfig): Boolean =
        config.values.isNotEmpty() &&
            saveConfiguredOutdoorSlot(com.rlcdpanel.watch.ventilation.OutdoorDefault.configuredSlot(config))

    /** Stores the next battery change that the tail screen found (tile index and date). */
    fun saveBatteryForecast(slotIndex: Int, dateMillis: Long) {
        store.put(emptyMap(), mapOf(KEY_FORECAST_DATE to dateMillis), mapOf(KEY_FORECAST_SLOT to slotIndex))
    }

    /** Removes the stored forecast, for a tail read without any forecast. */
    fun clearBatteryForecast() {
        store.put(emptyMap(), mapOf(KEY_FORECAST_DATE to NO_TIME), mapOf(KEY_FORECAST_SLOT to NO_SLOT))
    }

    /** Last stored forecast, or null for an empty cache or a slot outside 1 to 10. */
    fun readBatteryForecast(): CachedBatteryForecast? {
        val slot = store.getInt(KEY_FORECAST_SLOT, NO_SLOT)
        val date = store.getLong(KEY_FORECAST_DATE, NO_TIME)
        if (slot !in 1 until TelemetryFrame.TOTAL_TILES || date == NO_TIME) {
            return null
        }
        return CachedBatteryForecast(slot, date)
    }

    /** Stores the `cal=` mask of a `STATUS` read; a reply without the field clears the entry. */
    fun saveCalibrationDue(mask: Int?, atMillis: Long) {
        store.put(emptyMap(), mapOf(KEY_CAL_AT to if (mask == null) NO_TIME else atMillis), mapOf(KEY_CAL_MASK to (mask ?: NO_SLOT)))
    }

    /** Last stored mask, or null for an empty cache, a cleared entry or a mask outside 0 to 7ff. */
    fun readCalibrationDue(): CachedCalibrationDue? {
        val mask = store.getInt(KEY_CAL_MASK, NO_SLOT)
        val at = store.getLong(KEY_CAL_AT, NO_TIME)
        if (mask !in 0..MAX_CAL_MASK || at == NO_TIME) {
            return null
        }
        return CachedCalibrationDue(mask, at)
    }

    companion object {
        const val PREFS_NAME = "rlcd_telemetry_cache"

        /** A `cal=` mask older than 7 days gives no tile line. */
        const val CALIBRATION_MAX_AGE_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L
        private const val MAX_CAL_MASK = 0x7FF
        private const val KEY_CAL_MASK = "calibration_due_mask"
        private const val KEY_CAL_AT = "calibration_due_at"

        /** Freshness rule of `OutdoorResolver`: a frame older than 35 minutes is stale. */
        const val MAX_AGE_MILLIS: Long = 35L * 60L * 1000L

        private const val KEY_FORECAST_SLOT = "battery_forecast_slot"
        private const val KEY_FORECAST_DATE = "battery_forecast_date"
        private const val KEY_FOCUS = "focused_room"
        private const val NO_TIME = -1L
        private const val NO_SLOT = -1
        private const val UNSET = -2
        private const val KEY_OUTDOOR_MANUAL = "outdoor_manual"
        private const val KEY_OUTDOOR_CONFIGURED = "outdoor_configured"
        private const val KEY_OUTDOOR_SLOT = "outdoor_slot"
        private const val KEY_METEO_TEMP = "outdoor_meteo_temp"
        private const val KEY_METEO_RH = "outdoor_meteo_rh"
        private const val KEY_METEO_AT = "outdoor_meteo_at"

        private fun payloadKey(page: Int) = "payload_$page"
        private fun receivedKey(page: Int) = "received_$page"

        fun toHex(bytes: ByteArray): String =
            bytes.joinToString("") { String.format("%02X", it.toInt() and 0xFF) }

        /** Decodes hex text; null for an odd length or a non-hex character. */
        fun fromHex(text: String): ByteArray? {
            if (text.length % 2 != 0) {
                return null
            }
            val out = ByteArray(text.length / 2)
            for (i in out.indices) {
                val hi = Character.digit(text[i * 2], 16)
                val lo = Character.digit(text[i * 2 + 1], 16)
                if (hi < 0 || lo < 0) {
                    return null
                }
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }
    }
}
