package com.rlcdpanel.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryVoltagePickerTest {
    @Test
    fun stepsInTenMillivoltsAndStaysInTheFirmwareRange() {
        assertEquals(3710, BatteryVoltagePicker.step(3700, 10))
        assertEquals(3600, BatteryVoltagePicker.step(3700, -100))
        assertEquals(2500, BatteryVoltagePicker.step(2500, -10))
        assertEquals(4400, BatteryVoltagePicker.step(4400, 100))
        assertEquals(2500, BatteryVoltagePicker.step(2540, -100))
    }

    @Test
    fun defaultIsInsideTheRangeAndHintNamesBatteryPower() {
        assertTrue(BatteryVoltagePicker.DEFAULT in 2500..4400)
        assertEquals(0, BatteryVoltagePicker.DEFAULT % BatteryVoltagePicker.STEP)
        assertEquals("Auf Akku kalibrieren, nicht am USB-Netzteil.", BatteryVoltagePicker.HINT)
    }
}
