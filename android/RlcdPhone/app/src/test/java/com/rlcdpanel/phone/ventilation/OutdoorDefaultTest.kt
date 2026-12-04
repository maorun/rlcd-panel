package com.rlcdpanel.phone.ventilation

import com.rlcdpanel.phone.protocol.PanelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OutdoorDefaultTest {
    private val meteo = OutdoorSource.OpenMeteo()

    private fun config(vararg pairs: Pair<String, String>) = PanelConfig(mapOf(*pairs))

    @Test
    fun configuredSlotSelectsSensorSlot() {
        val source = OutdoorDefault.sourceFor(config("outdoor_slot" to "3", "slot3_name" to "TERRASSE"), meteo)
        assertEquals(OutdoorSource.SensorSlot(3, "TERRASSE"), source)
    }

    @Test
    fun slotTenIsAccepted() {
        assertEquals(10, (OutdoorDefault.sourceFor(config("outdoor_slot" to "10"), meteo) as OutdoorSource.SensorSlot).tileIndex)
    }

    @Test
    fun zeroMissingAndBadValuesFallBackToOpenMeteo() {
        for (c in listOf(config("outdoor_slot" to "0"), config(), config("outdoor_slot" to "x"), config("outdoor_slot" to "11"))) {
            assertSame(meteo, OutdoorDefault.sourceFor(c, meteo))
        }
    }

    @Test
    fun startupAppliesDefault() {
        val next = OutdoorDefault.reconcile(config("outdoor_slot" to "2"), null, meteo, meteo)
        assertEquals(2, (next as OutdoorSource.SensorSlot).tileIndex)
    }

    @Test
    fun unchangedKeyKeepsManualChoice() {
        val manual = OutdoorSource.SensorSlot(5, "X")
        assertSame(manual, OutdoorDefault.reconcile(config("outdoor_slot" to "2"), 2, manual, meteo))
    }

    @Test
    fun changedKeyReplacesManualChoice() {
        val manual = OutdoorSource.SensorSlot(5, "X")
        val next = OutdoorDefault.reconcile(config("outdoor_slot" to "4"), 2, manual, meteo)
        assertEquals(4, (next as OutdoorSource.SensorSlot).tileIndex)
    }

    @Test
    fun clearedKeyReturnsToOpenMeteo() {
        val sensor = OutdoorSource.SensorSlot(2, "X")
        assertSame(meteo, OutdoorDefault.reconcile(config("outdoor_slot" to "0"), 2, sensor, meteo))
    }

    @Test
    fun unchangedKeyRefreshesSlotName() {
        val current = OutdoorSource.SensorSlot(2, "OLD")
        val next = OutdoorDefault.reconcile(config("outdoor_slot" to "2", "slot2_name" to "NEU"), 2, current, meteo)
        assertEquals(OutdoorSource.SensorSlot(2, "NEU"), next)
    }

    @Test
    fun unchangedKeyKeepsManualOpenMeteo() {
        assertSame(meteo, OutdoorDefault.reconcile(config("outdoor_slot" to "2"), 2, meteo, meteo))
    }
}
