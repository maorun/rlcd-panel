import Foundation
import Testing
@testable import RlcdProtocol

/// `BATTERY CAL <mV>`: reads tests/fixtures/battery_cal_reply_sample.txt, the file of the Android phone tests.
@Suite struct BatteryCalTests {
    private static func fixtureData() throws -> Data {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { url.deleteLastPathComponent() }
        return try Data(contentsOf: url.appendingPathComponent("tests/fixtures/battery_cal_reply_sample.txt"))
    }

    private static func lines(of data: Data) -> [ConsoleReply] {
        var assembler = ReplyAssembler()
        return assembler.append(data)
    }

    @Test func fixtureGivesPanelMeasuredAndProposal() throws {
        guard case .frame(let lines)? = Self.lines(of: try Self.fixtureData()).first else {
            Issue.record("fixture is not a valid frame"); return
        }
        let r = try BatteryCalReply.parse(lines: lines)
        #expect(r.measured == 3700)
        #expect(r.panel == 3650)
        #expect(r.offset == 10)
        #expect(r.proposal == CalibrationReply.Proposal(key: "battery_offset_mv", value: "60"))
    }

    @Test func commandLineAcceptsOnlyTheFirmwareRange() {
        #expect(ConsoleCommand.batteryCal(3700).line == "BATTERY CAL 3700")
        #expect(ConsoleCommand.batteryCal(2500).line == "BATTERY CAL 2500")
        #expect(ConsoleCommand.batteryCal(4400).line == "BATTERY CAL 4400")
        #expect(ConsoleCommand.batteryCal(2499).line == nil)
        #expect(ConsoleCommand.batteryCal(4401).line == nil)
    }

    @Test func badNumberThrowsBadLine() {
        let head = "BATTERY CAL measured=37x0 panel=3650 offset=10"
        #expect(throws: ParseError.badLine(head)) {
            try BatteryCalReply.parse(lines: [head, "battery_offset_mv=60"])
        }
        let nan = "BATTERY CAL measured=3700 panel=--- offset=10"
        #expect(throws: ParseError.badLine(nan)) {
            try BatteryCalReply.parse(lines: [nan, "battery_offset_mv=60"])
        }
        let range = "BATTERY CAL measured=9999 panel=3650 offset=10"
        #expect(throws: ParseError.badLine(range)) {
            try BatteryCalReply.parse(lines: [range, "battery_offset_mv=60"])
        }
    }

    @Test func proposalOutsideTheKeyRangeThrowsBadLine() {
        #expect(throws: ParseError.badLine("battery_offset_mv=301")) {
            try BatteryCalReply.parse(lines: ["BATTERY CAL measured=3700 panel=3650 offset=10", "battery_offset_mv=301"])
        }
    }

    @Test func nonNumericProposalThrowsBadLine() {
        for bad in ["battery_offset_mv=abc", "battery_offset_mv=", "battery_offset_mv=1.5"] {
            #expect(throws: ParseError.badLine(bad)) {
                try BatteryCalReply.parse(lines: ["BATTERY CAL measured=3700 panel=3650 offset=10", bad])
            }
        }
    }

    @Test func leadingZeroOrRepeatedProposalThrowsBadLine() {
        let head = "BATTERY CAL measured=3700 panel=3650 offset=10"
        #expect(throws: ParseError.badLine("battery_offset_mv=060")) {
            try BatteryCalReply.parse(lines: [head, "battery_offset_mv=060"])
        }
        #expect(throws: ParseError.badLine("battery_offset_mv=70")) {
            try BatteryCalReply.parse(lines: [head, "battery_offset_mv=60", "battery_offset_mv=70"])
        }
    }

    @Test func repeatedOrUnknownKeyThrowsBadLine() {
        let dup = "BATTERY CAL measured=3700 measured=3701 offset=10"
        #expect(throws: ParseError.badLine(dup)) {
            try BatteryCalReply.parse(lines: [dup, "battery_offset_mv=60"])
        }
    }

    @Test func typedVoltageFollowsTheFirmwareRange() {
        #expect(BatteryCalReply.parseMillivolts(" 3700 ") == 3700)
        #expect(BatteryCalReply.parseMillivolts("2500") == 2500)
        #expect(BatteryCalReply.parseMillivolts("4400") == 4400)
        for bad in ["", "3.7", "-3700", "2499", "4401", "37000", "abc"] {
            #expect(BatteryCalReply.parseMillivolts(bad) == nil)
        }
    }

    @Test func errorMessageNamesTheCause() {
        #expect(BatteryCalReply.errorMessage("ERR NO_BATTERY") == "No battery cell found")
        #expect(BatteryCalReply.errorMessage("ERR BAD_ARG") == "Voltage outside 2500 to 4400 mV")
        #expect(BatteryCalReply.errorMessage("ERR X") == "Battery calibration failed: ERR X")
    }

    @Test func missingProposalLineThrowsMissingLine() {
        #expect(throws: ParseError.missingLine("battery_offset_mv")) {
            try BatteryCalReply.parse(lines: ["BATTERY CAL measured=3700 panel=3650 offset=10"])
        }
        #expect(throws: ParseError.missingLine("BATTERY CAL")) {
            try BatteryCalReply.parse(lines: ["battery_offset_mv=60"])
        }
    }

    @Test func wrongCrcLineIsCorrupt() throws {
        var text = try #require(String(data: try Self.fixtureData(), encoding: .utf8))
        text = text.replacingOccurrences(of: "CRC32 6d7c0853", with: "CRC32 6d7c0854")
        guard case .corrupt(.badCrc)? = Self.lines(of: Data(text.utf8)).first else {
            Issue.record("a wrong CRC32 line must give .corrupt"); return
        }
    }

    @Test func errBadArgIsAStatusReplyAndNoFrame() throws {
        let replies = Self.lines(of: Data("ERR BAD_ARG\n".utf8))
        #expect(replies == [.status("ERR BAD_ARG")])
        #expect(throws: ParseError.missingLine("BATTERY CAL")) {
            try BatteryCalReply.parse(lines: ["ERR BAD_ARG"])
        }
    }

    @Test func changesFollowTheActiveOffset() throws {
        let r = try BatteryCalReply.parse(lines: ["BATTERY CAL measured=3700 panel=3650 offset=10", "battery_offset_mv=60"])
        #expect(r.changes(current: nil) == [ConfigChange(key: "battery_offset_mv", old: "", new: "60")])
        #expect(r.changes(current: ["battery_offset_mv": "10"]) == [ConfigChange(key: "battery_offset_mv", old: "10", new: "60")])
        #expect(r.changes(current: ["battery_offset_mv": "60"]).isEmpty)
    }
}
