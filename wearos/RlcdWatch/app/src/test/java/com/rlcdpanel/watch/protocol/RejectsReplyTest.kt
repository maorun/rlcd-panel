package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RejectsReplyTest {
    private fun fixtureLines(): List<String> =
        Fixtures.file("rejects_reply_sample.txt").readLines().filter { !it.startsWith("CRC32") }

    private fun reply(vararg rows: String) = listOf("BEGIN REJECTS", RejectsReply.HEADER) + rows

    @Test
    fun sharedFixtureGivesRowsReasonsAndDropped() {
        val log = RejectsReply.parse(fixtureLines())
        assertEquals(
            listOf(
                RejectRow("AA:00:00:00:00:13", "METER", RejectReason.FULL, 2),
                RejectRow("AA:00:00:00:00:14", "ATC", RejectReason.UNASSIGNED, 1),
                RejectRow("AA:00:00:00:00:01", "WOIO", RejectReason.JUMP, 1),
                RejectRow("AA:00:00:00:00:15", "THERMOPRO", RejectReason.DISABLED, 255)
            ),
            log.rows
        )
        assertEquals(1, log.dropped)
        assertEquals("1 more sensor not listed", RejectsReply.droppedText(log.dropped))
    }

    @Test
    fun sharedFixtureCrcMatches() {
        val text = Fixtures.file("rejects_reply_sample.txt").readText()
        assertEquals(ConsoleReply.Frame(fixtureLines()), ReplyAssembler().append(text.toByteArray()))
    }

    @Test
    fun headerOnlyGivesEmptyList() {
        val log = RejectsReply.parse(reply())
        assertEquals(0, log.rows.size)
        assertEquals(0, log.dropped)
    }

    @Test
    fun reasonLostThrows() {
        assertThrows(ParseException::class.java) { RejectsReply.parse(reply("AA:00:00:00:00:02,ATC,LOST,1")) }
    }

    @Test
    fun missingBeginOrHeaderThrows() {
        assertThrows(ParseException::class.java) { RejectsReply.parse(listOf("BEGIN REJECTS", "a,b,c,d")) }
        assertThrows(ParseException::class.java) { RejectsReply.parse(emptyList()) }
    }

    @Test
    fun adviceOfEachFixtureRow() {
        val advice = RejectsReply.parse(fixtureLines()).rows.map { RejectsReply.advice(it.reason) }
        assertEquals(
            listOf(
                "Free a slot",
                "Set a fixed MAC or slot_auto_assign=1",
                "Check jump_limit_c and jump_limit_rh",
                "Set slot<N>_enabled=1"
            ),
            advice
        )
    }

    @Test
    fun weakAdvice() {
        assertEquals("Move the sensor or lower auto_assign_min_rssi", RejectsReply.advice(RejectReason.WEAK))
    }

    @Test
    fun droppedText() {
        assertEquals("1 more sensor not listed", RejectsReply.droppedText(1))
        assertEquals("2 more sensors not listed", RejectsReply.droppedText(2))
        assertNull(RejectsReply.droppedText(0))
    }

    private fun rssiFixtureLines(): List<String> =
        Fixtures.file("rejects_rssi_reply_sample.txt").readLines().filter { !it.startsWith("CRC32") }

    private fun rssiReply(vararg rows: String) = listOf("BEGIN REJECTS", RejectsReply.HEADER_RSSI) + rows

    @Test
    fun rssiFixtureParses() {
        val log = RejectsReply.parse(rssiFixtureLines())
        assertEquals(
            listOf(
                RejectRow("AA:00:00:00:00:13", "METER", RejectReason.FULL, 2, -58),
                RejectRow("AA:00:00:00:00:14", "ATC", RejectReason.UNASSIGNED, 1, -91),
                RejectRow("AA:00:00:00:00:01", "WOIO", RejectReason.JUMP, 1, null),
                RejectRow("AA:00:00:00:00:15", "THERMOPRO", RejectReason.DISABLED, 255, -45)
            ),
            log.rows
        )
        assertEquals(1, log.dropped)
    }

    @Test
    fun rssiFixtureCrcMatches() {
        val text = Fixtures.file("rejects_rssi_reply_sample.txt").readText()
        assertEquals(ConsoleReply.Frame(rssiFixtureLines()), ReplyAssembler().append(text.toByteArray()))
    }

    @Test
    fun oldHeaderGivesNullRssi() {
        assertEquals(listOf(null, null, null, null), RejectsReply.parse(fixtureLines()).rows.map { it.rssi })
    }

    @Test
    fun rssiTextShowsDbm() {
        assertEquals("-58 dBm", RejectsReply.rssiText(-58))
        assertNull(RejectsReply.rssiText(null))
    }

    @Test
    fun positiveRssiThrows() {
        assertThrows(ParseException::class.java) { RejectsReply.parse(rssiReply("AA:00:00:00:00:02,ATC,FULL,1,5")) }
    }

    @Test
    fun badRssiNumberThrows() {
        for (bad in listOf("x", "", "-", "--5", "-129", "1.5", "-1000")) {
            assertThrows(bad, ParseException::class.java) { RejectsReply.parse(rssiReply("AA:00:00:00:00:02,ATC,FULL,1,$bad")) }
        }
    }

    @Test
    fun rssiColumnCountMustMatchHeader() {
        assertThrows(ParseException::class.java) { RejectsReply.parse(rssiReply("AA:00:00:00:00:02,ATC,FULL,1")) }
        assertThrows(ParseException::class.java) { RejectsReply.parse(rssiReply("AA:00:00:00:00:02,ATC,FULL,1,-60,9")) }
        assertThrows(ParseException::class.java) { RejectsReply.parse(reply("AA:00:00:00:00:02,ATC,FULL,1,-60")) }
    }
}
