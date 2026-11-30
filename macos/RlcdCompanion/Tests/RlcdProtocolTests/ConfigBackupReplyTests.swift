import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct ConfigBackupReplyTests {
    private static func fixtureLines() throws -> [String] {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { url.deleteLastPathComponent() }
        let text = String(decoding: try Data(contentsOf: url.appendingPathComponent("tests/fixtures/config_backup_reply_sample.txt")), as: UTF8.self)
        return text.split(separator: "\n").map(String.init).filter { !$0.hasPrefix("CRC32") }
    }

    @Test func sharedFixtureParses() throws {
        #expect(try ConfigBackupReply.parse(lines: Self.fixtureLines()) == [
            ConfigBackupRow(key: "temp_offset_c", current: "-1.5", backup: "-1.9"),
            ConfigBackupRow(key: "mold_alert_limit_rh", current: "65", backup: "70"),
        ])
    }

    @Test func sharedFixtureCrcMatches() throws {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { url.deleteLastPathComponent() }
        let data = try Data(contentsOf: url.appendingPathComponent("tests/fixtures/config_backup_reply_sample.txt"))
        var assembler = ReplyAssembler()
        #expect(assembler.append(data) == [.frame(lines: try Self.fixtureLines())])
    }

    @Test func zeroRowsParse() throws {
        let lines = ["BEGIN CONFIG BACKUP", "key,current,backup", "END CONFIG BACKUP 0"]
        #expect(try ConfigBackupReply.parse(lines: lines).isEmpty)
        #expect(UndoPreview.from(lines: lines) == .nothingToUndo)
    }

    @Test func wrongColumnCountThrows() {
        let two = ["BEGIN CONFIG BACKUP", "key,current,backup", "temp_offset_c,-1.5", "END CONFIG BACKUP 1"]
        let four = ["BEGIN CONFIG BACKUP", "key,current,backup", "temp_offset_c,-1.5,-1.9,x", "END CONFIG BACKUP 1"]
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: two) }
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: four) }
        #expect(UndoPreview.from(lines: two) == .unavailable)
    }

    @Test func badFramesThrow() throws {
        let good = try Self.fixtureLines()
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: Array(good.dropFirst())) }
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: ["BEGIN CONFIG BACKUP", "a,b,c", "END CONFIG BACKUP 0"]) }
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: Array(good.dropLast())) }
        var wrongCount = good; wrongCount[wrongCount.count - 1] = "END CONFIG BACKUP 3"
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: wrongCount) }
        var unknown = good; unknown[2] = "no_such_key,1,2"
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: unknown) }
        var duplicate = good; duplicate[3] = good[2]
        #expect(throws: ParseError.self) { try ConfigBackupReply.parse(lines: duplicate) }
    }

    @Test func statusRepliesSelectThePreview() {
        #expect(UndoPreview.from(status: "ERR NO_BACKUP") == .nothingToUndo)
        #expect(UndoPreview.from(status: "ERR BAD_ARG") == .unavailable)
        #expect(UndoPreview.from(status: "ERR UNKNOWN") == .unavailable)
        #expect(UndoPreview.from(status: "ERR NO_CARD") == .failed("ERR NO_CARD"))
        #expect(UndoPreview.from(status: "ERR READ_FAILED") == .failed("ERR READ_FAILED"))
    }

    @Test func onlyRowsAndUnavailableOpenTheConfirmation() {
        let row = ConfigBackupRow(key: "temp_offset_c", current: "1", backup: "2")
        #expect(UndoPreview.rows([row]).opensConfirmation)
        #expect(UndoPreview.unavailable.opensConfirmation)
        #expect(!UndoPreview.nothingToUndo.opensConfirmation)
        #expect(!UndoPreview.failed("ERR NO_CARD").opensConfirmation)
    }

    @Test func summaryListsRowsAndCapsAtEight() {
        func rows(_ n: Int) -> [ConfigBackupRow] {
            ConfigSchema.entries.prefix(n).map { ConfigBackupRow(key: $0.key, current: "a", backup: "b") }
        }
        #expect(UndoPreview.unavailable.summary == nil)
        #expect(UndoPreview.nothingToUndo.summary == nil)
        let two = UndoPreview.rows(rows(2)).summary?.split(separator: "\n").map(String.init) ?? []
        #expect(two.count == 3)
        #expect(two[0] == "2 key(s) change (current -> backup):")
        #expect(two[1] == "\(ConfigSchema.entries[0].key): a -> b")
        let nine = UndoPreview.rows(rows(9)).summary?.split(separator: "\n").map(String.init) ?? []
        #expect(nine.count == 10) // header, 8 rows, +1 more
        #expect(nine.last == "+1 more")
    }

    @Test func rowTextShowsEmptyValues() {
        #expect(ConfigBackupRow(key: "slot1_name", current: "", backup: "KITCHEN").text == "slot1_name: (empty) -> KITCHEN")
        #expect(ConsoleCommand.configBackup.line == "CONFIG BACKUP")
    }
}
