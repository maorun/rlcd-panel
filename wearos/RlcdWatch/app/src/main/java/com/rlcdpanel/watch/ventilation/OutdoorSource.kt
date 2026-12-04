package com.rlcdpanel.watch.ventilation

import com.rlcdpanel.watch.protocol.PanelConfig

/**
 * Source for outdoor climate measurements.
 */
sealed class OutdoorSource {
    abstract val displayName: String

    data class OpenMeteo(
        val latitude: Double = 52.52,
        val longitude: Double = 13.41,
        val locationName: String = "Wetterdienst"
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

/**
 * Outdoor climate snapshot.
 */
data class OutdoorClimate(
    val tempC: Double,
    val rhPct: Double,
    val sourceName: String,
    val timestampMillis: Long
)

/** Default outdoor source from the panel key `outdoor_slot` (slot 1 to 10, tile index = slot). */
object OutdoorDefault {
    const val MAX_SLOT = 10

    /** Configured `outdoor_slot` (0 is off); 0 for a missing, malformed or out-of-range value. */
    fun configuredSlot(config: PanelConfig): Int =
        config.values["outdoor_slot"]?.trim()?.toIntOrNull()?.takeIf { it in 0..MAX_SLOT } ?: 0
}
