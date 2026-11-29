package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class TelemetryHistoryTest {
    private val min = 60_000L
    private val day = 24 * 60 * min
    private val utc = TimeZone.getTimeZone("UTC")
    private val t0 = 20_400 * day

    private class MemoryStore : TelemetryCacheStore {
        val strings = HashMap<String, String>()
        override fun getString(key: String): String? = strings[key]
        override fun getLong(key: String, default: Long): Long = default
        override fun getInt(key: String, default: Int): Int = default
        override fun put(strings: Map<String, String>, longs: Map<String, Long>, ints: Map<String, Int>) {
            this.strings.putAll(strings)
        }
    }

    private fun sample(at: Long, t: Double? = 20.0, h: Double? = 50.0) = HistorySample(at, t, h)

    @Test
    fun gateKeepsOneSampleEach15Minutes() {
        var list = emptyList<HistorySample>()
        list = TelemetryHistory.add(list, sample(t0))
        val same = TelemetryHistory.add(list, sample(t0 + 14 * min))
        assertEquals(1, same.size)
        list = TelemetryHistory.add(list, sample(t0 + 15 * min))
        assertEquals(2, list.size)
    }

    @Test
    fun samplesOlderThanSevenDaysAreDroppedAtWrite() {
        val list = listOf(sample(t0), sample(t0 + 1 * min))
        val result = TelemetryHistory.add(list, sample(t0 + 7 * day + 1 * min))
        // t0 is 7 days and 1 minute old and goes; t0 + 1 min is exactly 7 days old and stays.
        assertEquals(listOf(t0 + 1 * min, t0 + 7 * day + 1 * min), result.map { it.atMillis })
    }

    @Test
    fun clockThatRanBackDropsFutureSamples() {
        val list = listOf(sample(t0), sample(t0 + 15 * min), sample(t0 + 30 * min))
        // The sample at +30 lies after the new time; the gate then holds the new sample (5 min after +15).
        assertEquals(listOf(t0, t0 + 15 * min), TelemetryHistory.add(list, sample(t0 + 20 * min)).map { it.atMillis })
        assertEquals(listOf(t0), TelemetryHistory.add(list, sample(t0 + 5 * min)).map { it.atMillis })
        assertEquals(listOf(t0, t0 + 15 * min, t0 + 30 * min), TelemetryHistory.add(list.take(2), sample(t0 + 30 * min)).map { it.atMillis })
    }

    @Test
    fun dailyMinimumAndMaximum() {
        val d1 = (t0 / day) * day
        val list = listOf(
            sample(d1 + 1 * min, 18.0, 40.0),
            sample(d1 + 100 * min, 22.5, 55.0),
            sample(d1 + 200 * min, 20.0, null),
            sample(d1 + day + 5 * min, 19.0, 60.0)
        )
        val days = TelemetryHistory.daily(list, utc)
        assertEquals(2, days.size)
        assertEquals(d1, days[0].dayStartMillis)
        assertEquals(18.0, days[0].tempMin!!, 0.0)
        assertEquals(22.5, days[0].tempMax!!, 0.0)
        assertEquals(40.0, days[0].rhMin!!, 0.0)
        assertEquals(55.0, days[0].rhMax!!, 0.0)
        assertEquals(19.0, days[1].tempMax!!, 0.0)
        assertTrue(TelemetryHistory.daily(emptyList(), utc).isEmpty())
    }

    @Test
    fun dayWithoutValueGivesNull() {
        val d = TelemetryHistory.daily(listOf(sample(t0, null, null)), utc).single()
        assertNull(d.tempMin)
        assertNull(d.rhMax)
    }

    @Test
    fun encodeAndDecodeRoundTrip() {
        val list = listOf(sample(t0, 20.25, 51.5), sample(t0 + 15 * min, null, 40.0))
        assertEquals(list, TelemetryHistory.decode(TelemetryHistory.encode(list)))
        assertTrue(TelemetryHistory.decode("garbage;1,2").isEmpty())
        assertTrue(TelemetryHistory.decode(null).isEmpty())
    }

    @Test
    fun storeKeepsEachTileSeparate() {
        val store = TelemetryHistoryStore(MemoryStore())
        store.record(2, t0, 21.0, 45.0)
        store.record(2, t0 + 5 * min, 22.0, 46.0)
        store.record(3, t0 + 5 * min, 19.0, 60.0)
        assertEquals(1, store.read(2).size)
        assertEquals(1, store.read(3).size)
        assertTrue(store.read(4).isEmpty())
        store.record(2, t0 + 15 * min, 22.0, 46.0)
        assertEquals(2, store.read(2).size)
    }

    @Test
    fun unsetClockSampleChangesNothing() {
        val list = listOf(sample(t0))
        assertEquals(list, TelemetryHistory.add(list, sample(5 * min)))
        assertTrue(TelemetryHistory.add(emptyList(), sample(0)).isEmpty())
    }

    @Test
    fun frameRecordMapsPagesToTiles() {
        val store = TelemetryHistoryStore(MemoryStore())
        val tiles = List(6) { TelemetryTile(20.0 + it, 40.0 + it) }
        store.record(TelemetryFrame(1, 90, AlertMask(0), tiles, page = 0), t0)
        store.record(TelemetryFrame(2, 90, AlertMask(0), tiles, page = 1), t0)
        assertEquals(25.0, store.read(5).single().tempC!!, 0.0)
        assertEquals(20.0, store.read(6).single().tempC!!, 0.0)
        assertEquals(24.0, store.read(10).single().tempC!!, 0.0)
        assertTrue(store.read(0).size == 1)
    }

    @Test
    fun dailyCutsAtLocalMidnight() {
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        // 2026-03-28 23:30 UTC is 00:30 on 03-29 in Berlin (before the DST change at 01:00 UTC).
        val at = java.util.GregorianCalendar(utc).apply { clear(); set(2026, 2, 28, 23, 30) }.timeInMillis
        val days = TelemetryHistory.daily(listOf(sample(at - 60 * min, 10.0), sample(at, 12.0)), berlin)
        assertEquals(2, days.size)
        assertEquals(12.0, days[1].tempMax!!, 0.0)
    }
}
