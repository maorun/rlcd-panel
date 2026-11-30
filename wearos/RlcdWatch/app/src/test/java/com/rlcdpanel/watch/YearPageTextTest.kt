package com.rlcdpanel.watch

import com.rlcdpanel.watch.protocol.MonthSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class YearPageTextTest {
    @Test
    fun gapMonthShowsDashes() {
        val gap = MonthSummary(3, 0, null, null, null, null)
        assertEquals("Mär --", MoldSummaryScreenText.monthTitle(gap))
        assertEquals("Schimmel --  Hitze --", MoldSummaryScreenText.monthHours(gap))
    }

    @Test
    fun monthWithRowsShowsRangeAndHours() {
        val m = MonthSummary(1, 2, 8.5, 22.0, 5, null)
        assertEquals("Jan  8.5 bis 22.0 °C", MoldSummaryScreenText.monthTitle(m))
        assertEquals("Schimmel 5 h  Hitze --", MoldSummaryScreenText.monthHours(m))
    }

    @Test
    fun decemberUsesTheLastMonthName() {
        assertEquals("Dez --", MoldSummaryScreenText.monthTitle(MonthSummary(12, 0, null, null, null, null)))
    }

    @Test
    fun monthWithRowsButNoTemperatureShowsDashes() {
        val m = MonthSummary(2, 3, null, null, 0, 4)
        assertEquals("Feb  --", MoldSummaryScreenText.monthTitle(m))
        assertEquals("Schimmel 0 h  Hitze 4 h", MoldSummaryScreenText.monthHours(m))
    }
}
