package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReplyTest {
    private fun fixtureReply(): ConsoleReply =
        ReplyAssembler().append(Fixtures.file("crash_reply_sample.txt").readBytes())!!

    private fun frame(text: String): ConsoleReply = ReplyAssembler().append(withCrc(text).toByteArray())!!

    private fun withCrc(text: String): String {
        val crc = java.util.zip.CRC32().apply { update(text.toByteArray()) }.value
        return text + String.format("CRC32 %08x\n", crc)
    }

    @Test
    fun parsesTheRecordedReply() {
        val outcome = CrashReply.outcome(fixtureReply())
        val record = (outcome as CrashOutcome.Found).record
        assertEquals("loopTask", record.task)
        assertEquals(0x400d1234L, record.pc)
        assertEquals(29L, record.cause)
        assertEquals(listOf(0x400d1234L, 0x400d5678L, 0x40081abcL), record.backtrace)
        assertEquals("loopTask pc 400d1234 cause 29", record.summary)
        assertEquals("400d1234, 400d5678, 40081abc", record.backtraceText)
    }

    @Test
    fun crashNoneGivesNone() {
        assertEquals(CrashOutcome.None, CrashReply.outcome(frame("CRASH NONE\n")))
        assertNull(CrashReply.parse(listOf("CRASH NONE")))
    }

    @Test
    fun emptyBacktraceIsAllowed() {
        val record = CrashReply.parse(listOf("CRASH task=loopTask pc=400d1234 cause=4 bt="))!!
        assertTrue(record.backtrace.isEmpty())
        assertEquals("--", record.backtraceText)
    }

    @Test
    fun badHexValueFails() {
        for (line in listOf(
            "CRASH task=loopTask pc=400d123g cause=29 bt=400d1234",
            "CRASH task=loopTask pc=400d123 cause=29 bt=400d1234",
            "CRASH task=loopTask pc=400d1234 cause=29 bt=400d1234,zz",
            "CRASH task=loopTask pc=400d1234 cause=29 bt=400d1234,",
            "CRASH task=loopTask pc=400d1234 cause=x bt=",
            "CRASH task=loopTask pc=400d1234 cause=4294967296 bt=",
            "CRASH pc=400d1234 task=loopTask cause=1 bt="
        )) {
            assertThrows(line, ParseException::class.java) { CrashReply.parse(listOf(line)) }
            assertTrue(line, CrashReply.outcome(frame(line + "\n")) is CrashOutcome.Failed)
        }
    }

    @Test
    fun emptyTaskNameIsAllowed() {
        val record = CrashReply.parse(listOf("CRASH task= pc=400d1234 cause=1 bt=400d1234"))!!
        assertEquals("", record.task)
        assertEquals("(unnamed) pc 400d1234 cause 1", record.summary)
    }

    @Test
    fun backtraceAboveSixteenFails() {
        val bt = List(17) { "400d1234" }.joinToString(",")
        assertThrows(ParseException::class.java) { CrashReply.parse(listOf("CRASH task=t pc=400d1234 cause=1 bt=$bt")) }
        val ok = List(16) { "400d1234" }.joinToString(",")
        assertEquals(16, CrashReply.parse(listOf("CRASH task=t pc=400d1234 cause=1 bt=$ok"))!!.backtrace.size)
    }

    @Test
    fun extraOrMissingLinesFail() {
        assertThrows(ParseException::class.java) { CrashReply.parse(emptyList()) }
        assertThrows(ParseException::class.java) { CrashReply.parse(listOf("CRASH NONE", "CRASH NONE")) }
        assertThrows(ParseException::class.java) { CrashReply.parse(listOf("CRASH NONE", "x")) }
    }

    @Test
    fun missingCrcLineGivesFailed() {
        val assembler = ReplyAssembler()
        assertNull(assembler.append("CRASH NONE\n".toByteArray()))
        val outcome = CrashReply.outcome(assembler.timeout())
        assertTrue(outcome is CrashOutcome.Failed)
    }

    @Test
    fun badCrcGivesFailed() {
        val reply = ReplyAssembler().append("CRASH NONE\nCRC32 00000000\n".toByteArray())!!
        assertTrue(reply is ConsoleReply.Corrupt)
        assertTrue(CrashReply.outcome(reply) is CrashOutcome.Failed)
    }

    @Test
    fun errReplyGivesFailed() {
        val read = ReplyAssembler().append("ERR READ_FAILED\n".toByteArray())!!
        assertEquals(CrashOutcome.Failed("Absturzdaten nicht lesbar (beschädigt)"), CrashReply.outcome(read))
        val other = ReplyAssembler().append("ERR BAD_ARG\n".toByteArray())!!
        assertEquals(CrashOutcome.Failed("Panel meldet: ERR BAD_ARG"), CrashReply.outcome(other))
    }

    @Test
    fun clearReplyTexts() {
        val ok = ReplyAssembler().append("OK CRASH CLEAR\n".toByteArray())!!
        assertTrue(CrashReply.cleared(ok))
        assertEquals("Absturzdaten gelöscht", CrashReply.clearText(ok))
        val readOnly = ReplyAssembler().append("ERR READ_ONLY\n".toByteArray())!!
        assertFalse(CrashReply.cleared(readOnly))
        assertEquals(CrashReply.READ_ONLY_TEXT, CrashReply.clearText(readOnly))
        val failed = ReplyAssembler().append("ERR ERASE_FAILED\n".toByteArray())!!
        assertEquals("Panel konnte die Absturzdaten nicht löschen", CrashReply.clearText(failed))
    }

    @Test
    fun reportLinesCoverEachOutcome() {
        val found = CrashReply.outcome(fixtureReply())
        assertEquals(listOf("Crash: loopTask pc 400d1234 cause 29", "Backtrace: 400d1234, 400d5678, 40081abc"), CrashReply.reportLines(found, "--"))
        assertEquals(listOf("Crash: none"), CrashReply.reportLines(CrashOutcome.None, "--"))
        assertEquals(listOf("Crash: not read"), CrashReply.reportLines(null, "not read"))
    }

    @Test
    fun diagnosticsReportHoldsTheCrashSection() {
        val found = CrashReply.outcome(fixtureReply())
        val text = DiagnosticsReport.build(null, null, null, crash = found)
        assertTrue(text.contains("\n## CRASH\nCrash: loopTask pc 400d1234 cause 29\nBacktrace: 400d1234, 400d5678, 40081abc\n"))
        assertFalse(DiagnosticsReport.build(null, null, null).contains("## CRASH"))
        assertTrue(DiagnosticsReport.build(null, null, null, showMissingCrash = true, missing = "not read").contains("## CRASH\nCrash: not read\n"))
    }
}
