import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct HelpReplyTests {
    static func fixtureLines() throws -> [String] {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("tests/fixtures/help_reply_sample.txt")
        return try String(contentsOf: url, encoding: .utf8).split(separator: "\n").map(String.init)
            .filter { !$0.hasPrefix("CRC32") }
    }

    static func help() throws -> HelpReply { try HelpReply.parse(lines: fixtureLines()) }

    @Test func parsesFixture() throws {
        let h = try Self.help()
        #expect(h.rows.count == 46)
        #expect(h.row(forCommand: "CONFIG BACKUP") == HelpRow(word: "CONFIG BACKUP", usb: true, ble: 1, write: false, card: true))
        #expect(h.rows.first == HelpRow(word: "LIST", usb: true, ble: 1, write: false, card: true))
        #expect(h.row(forCommand: "SET BEGIN")?.ble == 2)
        #expect(h.row(forCommand: "SET")?.card == true)
    }

    @Test func rejectsBadInput() {
        #expect(throws: ParseError.self) { try HelpReply.parse(lines: ["BEGIN HELP", HelpReply.header, "X,1,3,0,0"]) }
        #expect(throws: ParseError.self) { try HelpReply.parse(lines: ["BEGIN HELP", HelpReply.header, "X,1,1,0"]) }
        #expect(throws: ParseError.self) { try HelpReply.parse(lines: ["BEGIN HELP", HelpReply.header, "X,1,1,0,0", "X,1,1,0,0"]) }
        #expect(throws: ParseError.self) { try HelpReply.parse(lines: ["BEGIN HELP", "bad"]) }
        #expect(throws: ParseError.self) { try HelpReply.parse(lines: ["BEGIN X"]) }
    }

    @Test func bleZeroIsUsbOnlyAtEachLevel() throws {
        let h = try Self.help()
        for level in 0...2 {
            for cmd in ["SCAN", "SCREEN", "DUMP x", "VERIFY x", "REBOOT", "NTP SYNC"] {
                #expect(h.availability(of: cmd, onUsb: false, bleConsoleLevel: level) == .unavailable(reason: "USB only"), Comment(rawValue: "\(cmd) \(level)"))
            }
        }
    }

    @Test func bleOneWorksAtEachLevel() throws {
        let h = try Self.help()
        for level in 0...2 {
            for cmd in ["STATUS", "CONFIG CHANGED", "TAIL 5", "SPREAD 12", "HELP", "SELFTEST"] {
                #expect(h.availability(of: cmd, onUsb: false, bleConsoleLevel: level).isAvailable, Comment(rawValue: "\(cmd) \(level)"))
            }
        }
    }

    @Test func bleTwoNeedsLevelTwo() throws {
        let h = try Self.help()
        for cmd in ["SET a=1", "SET BEGIN", "SET COMMIT", "MUTE 1", "TIME SET 2026-01-01T00:00:00", "RTC TRIM", "SLOT CLEAR 1", "ACK ALL", "SNOOZE 5"] {
            #expect(h.availability(of: cmd, onUsb: false, bleConsoleLevel: 1) == .unavailable(reason: "Needs ble_console=2"), Comment(rawValue: cmd))
            #expect(h.availability(of: cmd, onUsb: false, bleConsoleLevel: 0).reason == "Needs ble_console=2", Comment(rawValue: cmd))
            #expect(h.availability(of: cmd, onUsb: false, bleConsoleLevel: 2).isAvailable, Comment(rawValue: cmd))
        }
    }

    @Test func usbLinkAcceptsEveryFixtureWord() throws {
        let h = try Self.help()
        for row in h.rows {
            #expect(h.availability(of: row.word, onUsb: true, bleConsoleLevel: 0).isAvailable, Comment(rawValue: row.word))
        }
    }

    @Test func unknownWordStaysAvailable() throws {
        let h = try Self.help()
        #expect(h.row(forCommand: "FUTURE 1") == nil)
        #expect(h.availability(of: "FUTURE 1", onUsb: false, bleConsoleLevel: 1).isAvailable)
        #expect(h.row(forCommand: "SETX") == nil)
    }

    @Test func missingReplyKeepsEveryCommandAvailable() {
        for cmd in ["SCAN", "SET a=1", "REBOOT"] {
            #expect(HelpReply.availability(nil, of: cmd, onUsb: false, bleConsoleLevel: 0).isAvailable)
        }
    }
}
