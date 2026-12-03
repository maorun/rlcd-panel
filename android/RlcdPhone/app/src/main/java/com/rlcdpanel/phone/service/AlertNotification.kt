package com.rlcdpanel.phone.service

import com.rlcdpanel.phone.protocol.AlertMask
import com.rlcdpanel.phone.protocol.ClimateMath
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.TelemetryFrame
import java.util.Locale

/**
 * Text of the alert notification. The climate alerts name the room that caused them; every other bit,
 * and a frame without a usable tile, keeps the generic alert name.
 */
object AlertNotification {
    private const val BIT_FREEZER = 0
    private const val BIT_HUMIDITY = 1
    private const val BIT_SENSOR_LOST = 3
    private const val BIT_HEAT = 7
    /** Firmware default of `climate_alert_tiles` (63): the onboard tile and slots 1 to 5. */
    private const val DEFAULT_TILES = 63

    /**
     * Notification text of alert [bit] (0 to 7); empty for a bit outside this range.
     * [frame] must be the merged 11-tile frame, so that a tile index is also a tile name index.
     * The panel sends the two pages one after the other, so a tile of the other page can come from an earlier frame.
     */
    fun text(
        bit: Int,
        frame: TelemetryFrame?,
        config: PanelConfig,
        knownSlots: Set<Int> = emptySet()
    ): String {
        if (bit !in 0..7) return ""
        val generic = AlertMask(1 shl bit).names.joinToString(", ")
        if (frame == null) return generic
        val tiles = candidateTiles(frame, config)
        return when (bit) {
            BIT_FREEZER -> tiles.minByOrNull { it.temperature }?.let {
                "$generic: ${config.tileName(it.index)} ${format1(it.temperature)} °C"
            }
            BIT_HUMIDITY -> tiles.maxByOrNull { it.humidity }?.let {
                "$generic: ${config.tileName(it.index)} ${Math.round(it.humidity)} %RH"
            }
            BIT_SENSOR_LOST -> lostTileNames(frame, config, knownSlots)
                .takeIf { it.isNotEmpty() }
                ?.let { "$generic: ${it.joinToString(", ")}" }
            BIT_HEAT -> tiles.mapNotNull { tile -> ClimateMath.heatIndexC(tile.temperature, tile.humidity)?.let { tile to it } }
                .maxByOrNull { it.second }?.let { (tile, feels) ->
                    "$generic: ${config.tileName(tile.index)} feels like ${format1(feels)} °C"
                }
            else -> null
        } ?: generic
    }

    /** Text for every set bit of [mask], lowest bit first, joined with a comma. */
    fun text(
        mask: AlertMask,
        frame: TelemetryFrame?,
        config: PanelConfig,
        knownSlots: Set<Int> = emptySet()
    ): String =
        (0..7).filter { mask.rawValue shr it and 1 == 1 }.joinToString(", ") { text(it, frame, config, knownSlots) }

    /**
     * True when external [slot] (1 to 10) is enabled and configured in [config] or was seen valid in [knownSlots].
     */
    fun isExpectedSlot(
        slot: Int,
        config: PanelConfig,
        knownSlots: Set<Int> = emptySet()
    ): Boolean = slot in 1 until TelemetryFrame.TOTAL_TILES &&
        config.slotEnabled(slot) &&
        (config.slotMac(slot) != null || config.slotName(slot) != null || slot in knownSlots)

    /**
     * Tile indices (0 to 10) shown as cards on the phone dashboard: onboard (0), every valid slot, and every
     * expected external slot that is currently missing data.
     */
    fun visibleTileIndices(
        frame: TelemetryFrame,
        config: PanelConfig,
        knownSlots: Set<Int> = emptySet()
    ): List<Int> = frame.tiles.indices.filter { i ->
        i == 0 || frame.tiles[i].isValid || isExpectedSlot(i, config, knownSlots)
    }

    /**
     * True when an external card at [index] should show the `BAT LOW` badge. Lost cards without a valid reading
     * do not show `BAT LOW`, matching `ClimateWidgetModel`.
     */
    fun isCardBatteryLow(index: Int, frame: TelemetryFrame): Boolean =
        index != 0 && frame.alerts.contains(AlertMask.SENSOR_BATTERY) && (frame.tiles.getOrNull(index)?.isValid == true)

    /**
     * Names of external slots (1 to 10) that are expected (enabled and configured in [config] or in [knownSlots])
     * but currently have no valid reading in [frame].
     */
    fun lostTileNames(
        frame: TelemetryFrame,
        config: PanelConfig,
        knownSlots: Set<Int> = emptySet()
    ): List<String> {
        val result = ArrayList<String>()
        for (slot in 1 until TelemetryFrame.TOTAL_TILES) {
            if (!isExpectedSlot(slot, config, knownSlots)) continue
            val tile = frame.tiles.getOrNull(slot)
            if (tile == null || !tile.isValid) {
                result.add(config.tileName(slot))
            }
        }
        return result
    }

    private class Candidate(val index: Int, val temperature: Double, val humidity: Double)

    private fun candidateTiles(frame: TelemetryFrame, config: PanelConfig): List<Candidate> {
        val mask = config.values["climate_alert_tiles"]?.trim()?.toIntOrNull() ?: DEFAULT_TILES
        return frame.tiles.mapIndexedNotNull { index, tile ->
            val t = tile.temperatureC
            val h = tile.humidityPct
            if (t != null && h != null && mask shr index and 1 == 1) Candidate(index, t, h) else null
        }
    }

    private fun format1(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
}
