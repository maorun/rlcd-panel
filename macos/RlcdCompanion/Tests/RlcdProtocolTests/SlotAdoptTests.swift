import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct SlotAdoptTests {
    private static func fixtureLines(_ name: String) throws -> [String] {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("tests/fixtures/\(name)")
        return try String(contentsOf: url, encoding: .utf8).split(separator: "\n").map(String.init)
    }

    private static func helpLines() throws -> [String] {
        try fixtureLines("help_reply_sample.txt").filter { !$0.hasPrefix("CRC32") }
    }

    @Test func commandText() {
        #expect(ConsoleCommand.slotAdopt(2).line == "SLOT ADOPT 2")
        #expect(ConsoleCommand.slotAdopt(10).line == "SLOT ADOPT 10")
        #expect(ConsoleCommand.slotAdopt(0).line == nil)
        #expect(ConsoleCommand.slotAdopt(11).line == nil)
    }

    @Test func fixtureReplyGivesMacAndRssi() throws {
        let line = try #require(Self.fixtureLines("slot_adopt_reply_sample.txt").first)
        let reply = try #require(SlotAdoptReply.parse(line))
        #expect(reply == SlotAdoptReply(slot: 2, mac: "AA:BB:CC:DD:EE:09", rssi: -58))
        #expect(ConsoleCommand.slotAdoptMessage(line) == "Slot 2: adopted AA:BB:CC:DD:EE:09 (-58 dBm)")
    }

    @Test func badOkLinesGiveNil() {
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 0 AA:BB:CC:DD:EE:09 -58") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 11 AA:BB:CC:DD:EE:09 -58") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 02 AA:BB:CC:DD:EE:09 -58") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 2 AA:BB -58") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 2 AA:BB:CC:DD:EE:09 58") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT ADOPT 2 AA:BB:CC:DD:EE:09") == nil)
        #expect(SlotAdoptReply.parse("OK SLOT REPLACE 2") == nil)
    }

    @Test func errorTexts() {
        #expect(ConsoleCommand.slotAdoptMessage("ERR NO_CANDIDATE") == "No sensor near the panel")
        #expect(ConsoleCommand.slotAdoptMessage("ERR AMBIGUOUS") == "Move the other sensors away")
        #expect(ConsoleCommand.slotAdoptMessage("ERR DUPLICATE_MAC") == "Another slot already holds this MAC")
        #expect(ConsoleCommand.slotAdoptMessage("ERR NO_CARD") == "The panel found no MicroSD card")
        #expect(ConsoleCommand.slotAdoptMessage("ERR WRITE_FAILED") == "The panel could not write config.ini")
        #expect(ConsoleCommand.slotAdoptMessage("ERR TOO_LARGE") == "config.ini would be too large")
        #expect(ConsoleCommand.slotAdoptMessage("ERR BAD_ARG") == "The panel rejected the slot")
        #expect(ConsoleCommand.slotAdoptMessage("ERR READ_ONLY") == "Set ble_console=2 to apply")
        #expect(ConsoleCommand.slotAdoptMessage("ERR UNKNOWN") == "ERR UNKNOWN")
    }

    @Test func buttonShowsWhenHelpListsTheRow() throws {
        let help = try HelpReply.parse(lines: Self.helpLines())
        #expect(SlotAdopt.isListed(help))
    }

    @Test func buttonHidesWhenHelpHasNoRow() throws {
        let all = try Self.helpLines()
        let lines = all.filter { !$0.hasPrefix("SLOT ADOPT,") }
        #expect(lines.count == all.count - 1)
        let help = try HelpReply.parse(lines: lines)
        #expect(!SlotAdopt.isListed(help))
        #expect(!SlotAdopt.isListed(nil))
    }

    @Test func confirmationNamesTheKeysThatGoBack() {
        let text = SlotAdopt.confirmation(slot: 3)
        #expect(text.contains("to slot 3"))
        #expect(text.contains("slot3_temp_offset_c"))
        #expect(text.contains("slot3_rh_offset_pct"))
        #expect(text.contains("slot3_rh_gain"))
    }
}
