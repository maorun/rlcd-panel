package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YearOverviewTest {
    private fun sensor(tMin: Double?, tMax: Double?, mold: Int? = null, heat: Int? = null, dry: Int? = null) =
        DaysSensor(tMin, tMax, tMin?.let { 40.0 }, tMax?.let { 60.0 }, mold, dry, heat)

    /** A row with the onboard sensor [onboard] and empty slots. */
    private fun row(date: String, onboard: DaysSensor) =
        DaysRow(date, listOf(onboard) + List(DaysReply.SENSOR_COUNT - 1) { sensor(null, null) })

    @Test
    fun groupsRowsByMonthWithMinMaxAndHourSums() {
        val rows = listOf(
            row("2026-01-30", sensor(10.0, 20.0, mold = 2, heat = 1)),
            row("2026-01-31", sensor(8.5, 22.0, mold = 3, heat = 0)),
            row("2026-02-01", sensor(12.0, 15.0, mold = 0, heat = 4))
        )
        val months = YearOverview.months(rows, 0, 2026)
        assertEquals(12, months.size)
        val jan = months[0]
        assertEquals(1, jan.month)
        assertEquals(2, jan.days)
        assertEquals(8.5, jan.temperatureMinC!!, 0.0)
        assertEquals(22.0, jan.temperatureMaxC!!, 0.0)
        assertEquals(5, jan.moldHours)
        assertEquals(1, jan.heatHours)
        assertEquals(1, months[1].days)
        assertEquals(4, months[1].heatHours)
    }

    @Test
    fun monthWithoutRowsIsAGap() {
        val months = YearOverview.months(listOf(row("2026-03-05", sensor(1.0, 2.0, mold = 1))), 0, 2026)
        val feb = months[1]
        assertEquals(0, feb.days)
        assertTrue(feb.isGap)
        assertNull(feb.temperatureMinC)
        assertNull(feb.temperatureMaxC)
        assertNull(feb.moldHours)
        assertNull(feb.heatHours)
        assertFalse(months[2].isGap)
    }

    @Test
    fun rowsOfOtherYearsAndSensorsAreIgnored() {
        val rows = listOf(
            row("2025-03-05", sensor(-5.0, 30.0, mold = 9)),
            row("2026-03-05", sensor(1.0, 2.0, mold = 1))
        )
        val mar = YearOverview.months(rows, 0, 2026)[2]
        assertEquals(1, mar.days)
        assertEquals(1.0, mar.temperatureMinC!!, 0.0)
        assertEquals(1, mar.moldHours)
        // Slot 1 holds no value in any row.
        assertTrue(YearOverview.months(rows, 1, 2026).all { it.isGap })
    }

    @Test
    fun repeatedDateKeepsTheNewerRow() {
        val old = row("2026-04-10", sensor(5.0, 10.0, mold = 8))
        val newer = row("2026-04-10", sensor(6.0, 12.0, mold = 2))
        val merged = YearOverview.merge(listOf(old, row("2026-04-09", sensor(1.0, 2.0))), listOf(newer))
        assertEquals(listOf("2026-04-09", "2026-04-10"), merged.map { it.date })
        assertEquals(2, merged[1].sensors[0].moldHours)
        val apr = YearOverview.months(merged, 0, 2026)[3]
        assertEquals(2, apr.days)
        assertEquals(2, apr.moldHours)
    }

    @Test
    fun repeatedDateInOneListUsesTheLastRow() {
        val rows = listOf(row("2026-04-10", sensor(5.0, 10.0, mold = 8)), row("2026-04-10", sensor(6.0, 12.0, mold = 2)))
        assertEquals(1, YearOverview.merge(emptyList(), rows).size)
        assertEquals(2, YearOverview.months(rows, 0, 2026)[3].moldHours)
    }

    @Test
    fun dailyV5RowsHaveNoHeatHours() {
        val c = MutableList(DaysReply.COLUMNS_V5) { "" }
        c[0] = "2026-05-02"; c[1] = "10.0"; c[2] = "20.0"; c[4] = "40.0"; c[5] = "50.0"
        c[1 + 6 * DaysReply.SENSOR_COUNT + 5] = "3"
        val rows = DaysReply.parse(listOf("BEGIN DAYS 1", DaysReply.HEADER_V5, c.joinToString(",")))
        val may = YearOverview.months(rows, 0, 2026)[4]
        assertEquals(3, may.moldHours)
        assertNull(may.heatHours)
        assertEquals("--", YearOverview.hoursText(may.heatHours))
        assertEquals("3 h", YearOverview.hoursText(may.moldHours))
    }

    @Test
    fun heatSumKeepsKnownDaysWhenOtherDaysAreEmpty() {
        val rows = listOf(row("2026-06-01", sensor(10.0, 20.0, heat = null)), row("2026-06-02", sensor(10.0, 20.0, heat = 5)))
        assertEquals(5, YearOverview.months(rows, 0, 2026)[5].heatHours)
    }

    @Test
    fun yearsListsYearsWithValuesNewestFirst() {
        val rows = listOf(row("2025-12-31", sensor(1.0, 2.0)), row("2026-01-01", sensor(1.0, 2.0)), row("2024-01-01", sensor(null, null)))
        assertEquals(listOf(2026, 2025), YearOverview.years(rows))
    }

    @Test
    fun archiveRoundTripKeepsRowsAndDates() {
        val rows = listOf(
            row("2026-01-02", sensor(-3.5, 4.0, mold = 1, heat = 0, dry = 2)),
            row("2026-01-03", sensor(null, null))
        )
        val lines = YearOverview.encode(rows)
        assertEquals(DaysReply.HEADER, lines[1])
        val back = YearOverview.decode(lines)
        assertEquals(rows.map { it.date }, back.map { it.date })
        assertEquals(rows[0].sensors[0], back[0].sensors[0])
        assertEquals(rows[1].sensors, back[1].sensors)
    }

    @Test
    fun decodeOfBadTextGivesNoRows() {
        assertTrue(YearOverview.decode(listOf("garbage")).isEmpty())
        assertTrue(YearOverview.decode(emptyList()).isEmpty())
    }

    @Test
    fun mergeKeepsTheNewestMaxDaysAndDropsTheOldest() {
        val many = (0 until YearOverview.MAX_DAYS + 5).map { i ->
            row("%04d-%02d-%02d".format(2000 + i / 336, 1 + (i % 336) / 28, 1 + i % 28), sensor(1.0, 2.0))
        }
        val merged = YearOverview.merge(emptyList(), many)
        assertEquals(YearOverview.MAX_DAYS, merged.size)
        assertEquals(many[5].date, merged.first().date)
        assertEquals(many.last().date, merged.last().date)
    }

    @Test
    fun decodeSkipsABadRowAndKeepsTheOthers() {
        val good = YearOverview.encode(listOf(row("2026-01-02", sensor(1.0, 2.0, mold = 1)), row("2026-01-03", sensor(3.0, 4.0))))
        val lines = listOf(good[0], good[1], good[2], "2026-99-99,broken", good[3])
        assertEquals(listOf("2026-01-02", "2026-01-03"), YearOverview.decode(lines).map { it.date })
    }

    @Test
    fun decodeReadsMoreRowsThanOneReplyHolds() {
        val rows = (1..40).map { row("2026-02-%02d".format(1 + it % 28) .let { d -> if (it > 28) "2026-03-%02d".format(it - 28) else d }, sensor(1.0, 2.0)) }
        val unique = YearOverview.merge(emptyList(), rows)
        assertTrue(unique.size > DaysReply.MAX_ROWS)
        assertEquals(unique.size, YearOverview.decode(YearOverview.encode(unique)).size)
    }

    @Test
    fun olderV7RowKeepsHeatHoursWhenARepeatedV5RowHasNone() {
        val v7 = row("2026-07-01", sensor(10.0, 30.0, mold = 1, heat = 6))
        val v5 = row("2026-07-01", sensor(11.0, 29.0, mold = 2, heat = null))
        val merged = YearOverview.merge(listOf(v7), listOf(v5)).single().sensors[0]
        assertEquals(6, merged.heatHours)
        assertEquals(2, merged.moldHours)
        assertEquals(11.0, merged.temperatureMinC!!, 0.0)
    }
}
