package com.rlcdpanel.watch

import com.rlcdpanel.watch.protocol.DayRange
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class WeekHistoryTextTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun dayText() {
        // 1970-01-05 is a Monday.
        val d = DayRange(4 * 86_400_000L, 18.0, 22.5, 40.0, 55.0)
        assertEquals("Mo 18.0 .. 22.5 °C 40 .. 55 %", WeekHistoryText.dayText(d, utc))
        assertEquals("Mo -- °C -- %", WeekHistoryText.dayText(DayRange(4 * 86_400_000L, null, null, null, null), utc))
    }
}
