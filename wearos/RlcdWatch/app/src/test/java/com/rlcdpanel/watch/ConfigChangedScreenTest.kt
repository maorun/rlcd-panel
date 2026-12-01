package com.rlcdpanel.watch

import com.rlcdpanel.watch.protocol.ConfigWarning
import com.rlcdpanel.watch.protocol.ConsoleReply
import com.rlcdpanel.watch.protocol.Fixtures
import com.rlcdpanel.watch.protocol.PanelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigChangedScreenTest {
    private fun card(reason: String) = ConfigChangedText.warningCards(listOf(ConfigWarning("k", reason))).single()

    @Test
    fun doorIsOutdoorShowsTheEditorText() {
        assertEquals("k: door_ref_slot ist der Außen-Slot. Anderen Referenz-Slot wählen.", card("DOOR_IS_OUTDOOR"))
    }

    @Test
    fun wallWithoutOutdoorShowsTheEditorText() {
        assertEquals("k: WALL braucht outdoor_slot. outdoor_slot setzen oder wall_frsi_pct auf 0 setzen.", card("WALL_WITHOUT_OUTDOOR"))
    }

    @Test
    fun nightShorterShowsTheEditorText() {
        assertEquals("k: Kürzer als wake_interval_s. Der Nacht-Scan weckt dann öfter.", card("NIGHT_SHORTER"))
    }

    @Test
    fun outdoorAlertsShowsTheEditorText() {
        assertEquals("k: Die Außen-Kachel speist die Frost- und Schimmelalarme. Ihr Bit löschen.", card("OUTDOOR_ALERTS"))
    }

    @Test
    fun unknownReasonShowsTheRawReason() {
        assertEquals("k: FUTURE_RULE", card("FUTURE_RULE"))
    }

    @Test
    fun emptyListGivesNoCard() {
        assertTrue(ConfigChangedText.warningCards(emptyList()).isEmpty())
    }

    @Test
    fun fixtureGivesOneCardForEachWarningInReplyOrder() {
        val lines = Fixtures.file("config_reply_warn_sample.txt").readLines().filter { !it.startsWith("CRC32") }
        val warnings = PanelConfig.parseConfigReply(lines).warnings
        assertEquals(
            listOf(
                "door_ref_slot: ${ConfigWarning("door_ref_slot", "DOOR_IS_OUTDOOR").text}",
                "night_wake_interval_s: ${ConfigWarning("night_wake_interval_s", "NIGHT_SHORTER").text}",
                "climate_alert_tiles: ${ConfigWarning("climate_alert_tiles", "OUTDOOR_ALERTS").text}"
            ),
            ConfigChangedText.warningCards(warnings)
        )
    }

    @Test
    fun longRawReasonIsCut() {
        assertEquals("k: " + "X".repeat(80), card("X".repeat(200)))
    }

    @Test
    fun errorReplyGivesNoWarning() {
        assertTrue(ConfigChangedText.warningsOf(ConsoleReply.Status("ERR READ_ONLY")).isEmpty())
    }

    @Test
    fun frameReplyGivesItsWarnings() {
        val lines = listOf("temp_unit=C", "SOURCE SD", "WARN key=wall_frsi_pct reason=WALL_WITHOUT_OUTDOOR")
        assertEquals(listOf(ConfigWarning("wall_frsi_pct", "WALL_WITHOUT_OUTDOOR")), ConfigChangedText.warningsOf(ConsoleReply.Frame(lines)))
    }

    @Test
    fun cardCountIsBoundedAndDuplicatesDrop() {
        val many = (1..20).map { ConfigWarning("k$it", "NIGHT_SHORTER") }
        assertEquals(8, ConfigChangedText.warningCards(many).size)
        assertEquals(1, ConfigChangedText.warningCards(listOf(many[0], many[0])).size)
    }

    private val loaded = ConfigChangedState(loaded = true, isReading = true)

    @Test
    fun afterFrameTheWarningsAreSetAndReadingEnds() {
        val reply = ConsoleReply.Frame(listOf("WARN key=door_ref_slot reason=DOOR_IS_OUTDOOR"))
        val out = ConfigChangedText.afterWarningRead(loaded, reply)
        assertEquals(listOf(ConfigWarning("door_ref_slot", "DOOR_IS_OUTDOOR")), out.warnings)
        assertTrue(!out.isReading && out.message == null)
    }

    @Test
    fun oldFirmwareFrameGivesNoCard() {
        val out = ConfigChangedText.afterWarningRead(loaded, ConsoleReply.Frame(listOf("temp_unit=C")))
        assertTrue(out.warnings.isEmpty() && out.message == null)
    }

    @Test
    fun failedReadShowsTheNoteAndKeepsTheKeys() {
        val out = ConfigChangedText.afterWarningRead(loaded, ConsoleReply.Status("ERR TIMEOUT"))
        assertEquals(ConfigChangedText.WARN_FAILED, out.message)
        assertTrue(out.loaded && !out.isReading && out.warnings.isEmpty())
    }

    @Test
    fun notLoadedStateStaysUnchanged() {
        val idle = ConfigChangedState()
        assertEquals(idle, ConfigChangedText.afterWarningRead(idle, ConsoleReply.Frame(emptyList())))
    }

    @Test
    fun duplicatesDropBeforeTheCap() {
        val list = (1..9).flatMap { listOf(ConfigWarning("k$it", "NIGHT_SHORTER"), ConfigWarning("k$it", "NIGHT_SHORTER")) }
        assertEquals(8, ConfigChangedText.warningCards(list).size)
        assertEquals("k8", ConfigChangedText.warningCards(list).last().substringBefore(":"))
    }

    @Test
    fun corruptReplyShowsTheNoteAndKeepsTheKeys() {
        val out = ConfigChangedText.afterWarningRead(loaded, ConsoleReply.Corrupt(com.rlcdpanel.watch.protocol.ReplyError.Timeout))
        assertEquals(ConfigChangedText.WARN_FAILED, out.message)
        assertTrue(out.loaded && !out.isReading && out.warnings.isEmpty())
    }

    @Test
    fun knownReasonsNeverUseTheFallbackText() {
        listOf("DOOR_IS_OUTDOOR", "WALL_WITHOUT_OUTDOOR", "NIGHT_SHORTER", "OUTDOOR_ALERTS").forEach {
            assertTrue(!ConfigWarning("k", it).text.startsWith("Konflikt:"))
        }
    }

    @Test
    fun corruptReplyShowsTheNoteAndKeepsTheKeys() {
        val out = ConfigChangedText.afterWarningRead(loaded, ConsoleReply.Corrupt(com.rlcdpanel.watch.protocol.ReplyError.Timeout))
        assertEquals(ConfigChangedText.WARN_FAILED, out.message)
        assertTrue(out.loaded && !out.isReading && out.warnings.isEmpty())
    }

    @Test
    fun knownReasonsNeverUseTheFallbackText() {
        listOf("DOOR_IS_OUTDOOR", "WALL_WITHOUT_OUTDOOR", "NIGHT_SHORTER", "OUTDOOR_ALERTS").forEach {
            assertTrue(!ConfigWarning("k", it).text.startsWith("Konflikt:"))
        }
    }
}
