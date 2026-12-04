package com.rlcdpanel.phone.ventilation

import com.rlcdpanel.phone.protocol.PanelConfig

/**
 * Source for outdoor climate measurements.
 */
sealed class OutdoorSource {
    abstract val displayName: String

    data class OpenMeteo(
        val latitude: Double = OutdoorLocation.DEFAULT_LATITUDE,
        val longitude: Double = OutdoorLocation.DEFAULT_LONGITUDE,
        val locationName: String = OutdoorLocation.DEFAULT_NAME
    ) : OutdoorSource() {
        override val displayName: String
            get() = locationName
    }

    data class SensorSlot(
        val tileIndex: Int,
        val slotName: String
    ) : OutdoorSource() {
        override val displayName: String
            get() = slotName
    }
}

/** Open-Meteo source for a stored location. */
fun OutdoorLocation.toSource(): OutdoorSource.OpenMeteo =
    OutdoorSource.OpenMeteo(latitude, longitude, name)

/**
 * Outdoor climate snapshot.
 */
data class OutdoorClimate(
    val tempC: Double,
    val rhPct: Double,
    val sourceName: String,
    val timestampMillis: Long
)

/**
 * Default outdoor source from the panel key `outdoor_slot`. Slot 1 to 10 is the sensor slot (tile index = slot);
 * 0, a missing key or a bad value selects Open-Meteo.
 */
object OutdoorDefault {
    const val MAX_SLOT = 10

    /** Configured `outdoor_slot` (0 is off); 0 for a missing, malformed or out-of-range value. */
    fun configuredSlot(config: PanelConfig): Int =
        config.values["outdoor_slot"]?.trim()?.toIntOrNull()?.takeIf { it in 0..MAX_SLOT } ?: 0

    /** [OutdoorSource.SensorSlot] of the configured slot, or [fallback] when `outdoor_slot` is 0 or unset. */
    fun sourceFor(config: PanelConfig, fallback: OutdoorSource.OpenMeteo): OutdoorSource {
        val slot = configuredSlot(config)
        return if (slot == 0) fallback else OutdoorSource.SensorSlot(slot, config.tileName(slot))
    }

    /**
     * Source after a config load. An unchanged `outdoor_slot` ([previousConfigured] equal) keeps the [current]
     * source, so a manual choice stays. A new value, or [previousConfigured] null at startup, applies the default.
     */
    fun reconcile(
        config: PanelConfig,
        previousConfigured: Int?,
        current: OutdoorSource,
        fallback: OutdoorSource.OpenMeteo
    ): OutdoorSource {
        if (previousConfigured != configuredSlot(config)) return sourceFor(config, fallback)
        // Same key: keep a manual choice, but refresh the name of the configured sensor slot.
        return if (current is OutdoorSource.SensorSlot && current.tileIndex == previousConfigured) {
            current.copy(slotName = config.tileName(current.tileIndex))
        } else {
            current
        }
    }
}
