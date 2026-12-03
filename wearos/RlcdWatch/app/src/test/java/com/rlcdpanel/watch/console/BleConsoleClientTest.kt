package com.rlcdpanel.watch.console

import com.rlcdpanel.watch.protocol.ConsoleReply
import com.rlcdpanel.watch.protocol.ConsoleWire
import com.rlcdpanel.watch.protocol.HelpReply
import com.rlcdpanel.watch.protocol.ReplyError
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BleConsoleClientTest {

    @Test
    fun sendWritesCommandPlusNewline() {
        assertArrayEquals("CONFIG\n".toByteArray(), ConsoleWire.frame("CONFIG"))
        assertArrayEquals("STATUS\n".toByteArray(), ConsoleWire.frame("STATUS"))
    }

    @Test
    fun commandWithLineBreakOrEmptyIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ConsoleWire.frame("") }
        assertThrows(IllegalArgumentException::class.java) { ConsoleWire.frame("STATUS\nCONFIG") }
        assertThrows(IllegalArgumentException::class.java) { ConsoleWire.frame("STATUS\r") }
    }

    @Test
    fun chunksFollowMtuMinusThree() {
        val frame = ConsoleWire.frame("SET slot1_name=Wohnzimmer") // 26 bytes
        val chunks = ConsoleWire.chunks(frame, 10) // 7 bytes per write
        assertEquals(listOf(7, 7, 7, 5), chunks.map { it.size })
        assertArrayEquals(frame, chunks.fold(ByteArray(0)) { acc, c -> acc + c })
    }

    @Test
    fun shortCommandFitsOneChunkAtMtu185() {
        val chunks = ConsoleWire.chunks(ConsoleWire.frame("CONFIG"), 185)
        assertEquals(1, chunks.size)
        assertArrayEquals("CONFIG\n".toByteArray(), chunks[0])
    }

    @Test
    fun tinyMtuStillWritesOneByteAtATime() {
        assertEquals(7, ConsoleWire.chunks(ConsoleWire.frame("CONFIG"), 3).size)
        assertEquals(7, ConsoleWire.chunks(ConsoleWire.frame("CONFIG"), 0).size)
    }

    @Test
    fun defaultMtuGivesTwentyByteChunks() {
        val chunks = ConsoleWire.chunks(ConsoleWire.frame("A".repeat(44)), ConsoleWire.DEFAULT_MTU)
        assertEquals(listOf(20, 20, 5), chunks.map { it.size })
    }

    @Test
    fun cooldownWaitsTheRemainingTimeAfterTheLastCommand() {
        assertEquals(BleConsoleClient.COOLDOWN_MS, BleConsoleClient.cooldownRemaining(1000, 1000))
        assertEquals(200L, BleConsoleClient.cooldownRemaining(1300, 1000))
        assertEquals(0L, BleConsoleClient.cooldownRemaining(1500, 1000))
        assertEquals(0L, BleConsoleClient.cooldownRemaining(9000, 1000))
    }

    @Test
    fun noCooldownBeforeTheFirstCommand() {
        assertEquals(0L, BleConsoleClient.cooldownRemaining(10, null))
    }

    @Test
    fun cooldownIsClampedWhenTheClockRunsBack() {
        assertEquals(BleConsoleClient.COOLDOWN_MS, BleConsoleClient.cooldownRemaining(500, 1000))
        assertEquals(1L, BleConsoleClient.cooldownRemaining(1499, 1000))
    }

    @Test
    fun sessionQueueRunsHelpLevelAndTargetOnOneConnection() {
        val queue = BleConsoleSessionQueue()
        assertEquals(listOf(HelpReply.COMMAND, HelpReply.LEVEL_COMMAND, "CONFIG"), queue.prepare("CONFIG", true))
        assertEquals("HELP", queue.currentCommand())

        var sessionCalls = 0
        var sessionHelp: HelpReply? = null
        var sessionLevel: Int? = null
        val onSession: (HelpReply?, Int?) -> Unit = { h, level ->
            sessionCalls++
            sessionHelp = h
            sessionLevel = level
        }

        val helpFrame = ConsoleReply.Frame(listOf("BEGIN HELP", "command,usb,ble,write,card", "CONFIG,1,1,0,0"))
        assertEquals(HelpReply.LEVEL_COMMAND, queue.onReply(helpFrame, onSession))
        assertEquals(true, queue.help?.row("CONFIG") != null)
        assertEquals(0, sessionCalls)

        val levelFrame = ConsoleReply.Frame(listOf("ble_console=2"))
        assertEquals("CONFIG", queue.onReply(levelFrame, onSession))
        assertEquals(1, sessionCalls)
        assertEquals(true, sessionHelp?.row("CONFIG") != null)
        assertEquals(2, sessionLevel)
        assertEquals(2, queue.bleConsoleLevel)

        val configFrame = ConsoleReply.Frame(listOf("ble_console=2", "SOURCE SD"))
        assertNull(queue.onReply(configFrame, onSession))

        // Second command in the same session runs directly without HELP or CONFIG ble_console.
        assertEquals(listOf("STATUS"), queue.prepare("STATUS", true))
        // Canceling on a post-session command preserves sessionRead, help, and bleConsoleLevel.
        queue.onCancel()
        assertEquals(true, queue.help?.row("CONFIG") != null)
        assertEquals(2, queue.bleConsoleLevel)
        assertEquals(listOf("STATUS"), queue.prepare("STATUS", true))
        assertNull(queue.onReply(ConsoleReply.Frame(listOf("POWER src=USB")), onSession))

        // Direct HELP or CONFIG ble_console calls queue a single command even when sessionRead is false.
        val fresh = BleConsoleSessionQueue()
        assertEquals(listOf(HelpReply.COMMAND), fresh.prepare(HelpReply.COMMAND, true))
        fresh.onCancel()
        assertEquals(listOf(HelpReply.LEVEL_COMMAND), fresh.prepare(HelpReply.LEVEL_COMMAND, true))
        fresh.onCancel()

        // endSession() forces HELP and CONFIG ble_console on the next send.
        queue.endSession()
        assertEquals(listOf(HelpReply.COMMAND, HelpReply.LEVEL_COMMAND, "STATUS"), queue.prepare("STATUS", true))
    }

    @Test
    fun sessionQueueAbortsOnLinkFailureAndResetsSession() {
        val queue = BleConsoleSessionQueue()
        queue.prepare("CONFIG", true)
        assertNull(queue.onReply(ConsoleReply.Corrupt(ReplyError.Timeout), null))
        assertNull(queue.currentCommand())
        assertNull(queue.help)
        // Next send reads the session again.
        assertEquals(listOf(HelpReply.COMMAND, HelpReply.LEVEL_COMMAND, "CONFIG"), queue.prepare("CONFIG", true))
    }

    @Test
    fun sessionQueueContinuesAfterNonLinkHelpError() {
        val queue = BleConsoleSessionQueue()
        queue.prepare("CONFIG", true)
        assertEquals(HelpReply.LEVEL_COMMAND, queue.onReply(ConsoleReply.Status("ERR UNKNOWN"), null))
        assertNull(queue.help)
        assertEquals("CONFIG", queue.onReply(ConsoleReply.Frame(listOf("ble_console=1")), null))
        assertEquals(1, queue.bleConsoleLevel)
        assertNull(queue.onReply(ConsoleReply.Frame(listOf("SOURCE SD")), null))
        assertEquals(listOf("STATUS"), queue.prepare("STATUS", true))
    }

    @Test
    fun sessionQueueResetsOnSecondStepFailureAndOnCancel() {
        val queue = BleConsoleSessionQueue()
        queue.prepare("CONFIG", true)
        val helpFrame = ConsoleReply.Frame(listOf("BEGIN HELP", "command,usb,ble,write,card", "CONFIG,1,1,0,0"))
        assertEquals(HelpReply.LEVEL_COMMAND, queue.onReply(helpFrame, null))

        var sessionCalls = 0
        var lastHelp: HelpReply? = HelpReply.parse(listOf("BEGIN HELP", "command,usb,ble,write,card", "CONFIG,1,1,0,0"))
        var lastLevel: Int? = -1
        assertNull(queue.onReply(ConsoleReply.Corrupt(ReplyError.Timeout)) { h, level ->
            sessionCalls++
            lastHelp = h
            lastLevel = level
        })
        assertEquals(1, sessionCalls)
        assertNull(lastHelp)
        assertNull(lastLevel)
        assertNull(queue.currentCommand())
        assertNull(queue.help)
        assertNull(queue.bleConsoleLevel)
        // Next send reads the session again.
        assertEquals(listOf(HelpReply.COMMAND, HelpReply.LEVEL_COMMAND, "CONFIG"), queue.prepare("CONFIG", true))

        // onCancel() during sessionPending drops half-read state and resets sessionRead.
        queue.onReply(helpFrame, null)
        queue.onCancel()
        assertNull(queue.currentCommand())
        assertNull(queue.help)
        assertNull(queue.bleConsoleLevel)
        assertEquals(listOf(HelpReply.COMMAND, HelpReply.LEVEL_COMMAND, "CONFIG"), queue.prepare("CONFIG", true))
    }

    @Test
    fun sessionQueueWithReadSessionOffQueuesSingleCommand() {
        val queue = BleConsoleSessionQueue()
        assertEquals(listOf("CONFIG"), queue.prepare("CONFIG", false))
        assertNull(queue.onReply(ConsoleReply.Frame(listOf("SOURCE SD")), null))
        assertNull(queue.help)
        assertNull(queue.bleConsoleLevel)
    }
}
