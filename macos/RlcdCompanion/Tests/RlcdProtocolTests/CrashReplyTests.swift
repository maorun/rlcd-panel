import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct CrashReplyTests {
    private static func fixtureData() throws -> Data {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { url.deleteLastPathComponent() }
        return try Data(contentsOf: url.appendingPathComponent("tests/fixtures/crash_reply_sample.txt"))
    }

    private static func fixtureLines() throws -> [String] {
        String(decoding: try fixtureData(), as: UTF8.self).split(separator: "\n").map(String.init).filter { !$0.hasPrefix("CRC32") }
    }

    /// A frame with the correct CRC-32 line, as the firmware sends it.
    private static func frame(_ text: String) -> Data {
        var crc: UInt32 = 0xFFFF_FFFF
        for byte in text.utf8 {
            crc ^= UInt32(byte)
            for _ in 0..<8 { crc = (crc & 1) != 0 ? (crc >> 1) ^ 0xEDB8_8320 : crc >> 1 }
        }
        let value = ~crc
        let hex = String(value, radix: 16)
        return Data((text + "CRC32 " + String(repeating: "0", count: 8 - hex.count) + hex + "\n").utf8)
    }

    @Test func sharedFixtureParses() throws {
        let reply = try CrashReply.parse(lines: Self.fixtureLines())
        #expect(reply == .found(CrashRecord(task: "loopTask", pc: 0x400d1234, cause: 29, backtrace: [0x400d1234, 0x400d5678, 0x40081abc])))
        guard case let .found(record) = reply else { Issue.record("no record"); return }
        #expect(record.summary == "loopTask pc 400d1234 cause 29")
        #expect(record.backtraceText == "400d1234, 400d5678, 40081abc")
    }

    @Test func sharedFixtureCrcMatches() throws {
        var assembler = ReplyAssembler()
        #expect(assembler.append(try Self.fixtureData()) == [.frame(lines: try Self.fixtureLines())])
    }

    @Test func crashNoneParses() throws {
        #expect(try CrashReply.parse(lines: ["CRASH NONE"]) == .noCrash)
        var assembler = ReplyAssembler()
        #expect(assembler.append(Self.frame("CRASH NONE\n")) == [.frame(lines: ["CRASH NONE"])])
        #expect(CrashReply.noCrash.reportLines == ["Crash: none"])
    }

    @Test func emptyBacktraceParses() throws {
        let reply = try CrashReply.parse(lines: ["CRASH task=loopTask pc=400d1234 cause=4 bt="])
        #expect(reply == .found(CrashRecord(task: "loopTask", pc: 0x400d1234, cause: 4, backtrace: [])))
        guard case let .found(record) = reply else { return }
        #expect(record.backtraceText == "--")
    }

    @Test func badHexValueThrows() {
        for line in [
            "CRASH task=loopTask pc=400d123g cause=29 bt=400d1234",
            "CRASH task=loopTask pc=400d123 cause=29 bt=400d1234",
            "CRASH task=loopTask pc=+00d1234 cause=29 bt=400d1234",
            "CRASH task=loopTask pc=400D1234 cause=29 bt=400d1234",
            "CRASH task=loopTask pc=400d1234 cause=29 bt=400d1234,zz",
            "CRASH task=loopTask pc=400d1234 cause=29 bt=400d1234,",
            "CRASH task=loopTask pc=400d1234 cause=x bt=",
            "CRASH task=loopTask pc=400d1234 cause=4294967296 bt=",
            "CRASH pc=400d1234 task=loopTask cause=1 bt=",
        ] {
            #expect(throws: ParseError.self, "\(line)") { try CrashReply.parse(lines: [line]) }
        }
    }

    @Test func emptyTaskNameParses() throws {
        guard case let .found(record) = try CrashReply.parse(lines: ["CRASH task= pc=400d1234 cause=1 bt=400d1234"]) else { Issue.record("no record"); return }
        #expect(record.task == "")
        #expect(record.summary == "(unnamed) pc 400d1234 cause 1")
    }

    @Test func backtraceLimitIsSixteen() throws {
        let sixteen = Array(repeating: "400d1234", count: 16).joined(separator: ",")
        let seventeen = Array(repeating: "400d1234", count: 17).joined(separator: ",")
        guard case let .found(record) = try CrashReply.parse(lines: ["CRASH task=t pc=400d1234 cause=1 bt=\(sixteen)"]) else { Issue.record("no record"); return }
        #expect(record.backtrace.count == 16)
        #expect(throws: ParseError.self) { try CrashReply.parse(lines: ["CRASH task=t pc=400d1234 cause=1 bt=\(seventeen)"]) }
    }

    @Test func missingOrExtraLinesThrow() {
        #expect(throws: ParseError.missingLine("CRASH")) { try CrashReply.parse(lines: []) }
        #expect(throws: ParseError.self) { try CrashReply.parse(lines: ["CRASH NONE", "CRASH NONE"]) }
        #expect(throws: ParseError.self) { try CrashReply.parse(lines: ["CRASH NONE", "extra"]) }
    }

    @Test func missingCrcLineGivesNoReply() {
        var assembler = ReplyAssembler()
        // Without the CRC32 line the frame stays open: the app ends it with the command timeout.
        #expect(assembler.append(Data("CRASH NONE\n".utf8)).isEmpty)
    }

    @Test func badCrcIsRejected() {
        var assembler = ReplyAssembler()
        let replies = assembler.append(Data("CRASH NONE\nCRC32 00000000\n".utf8))
        guard case .corrupt? = replies.first else { Issue.record("expected a corrupt reply"); return }
    }

    @Test func errReplyBecomesText() {
        var assembler = ReplyAssembler()
        #expect(assembler.append(Data("ERR READ_FAILED\n".utf8)) == [.status("ERR READ_FAILED")])
        #expect(CrashReply.errorMessage("ERR READ_FAILED") == "The crash record is unreadable (corrupt)")
        #expect(CrashReply.errorMessage("ERR BAD_ARG") == "The panel rejected the command")
        #expect(CrashReply.errorMessage("ERR UNKNOWN") == "ERR UNKNOWN")
    }

    @Test func clearReplyTexts() {
        #expect(CrashReply.clearMessage("OK CRASH CLEAR") == "Crash record cleared")
        #expect(CrashReply.clearMessage("ERR ERASE_FAILED") == "The panel could not erase the crash record")
        #expect(CrashReply.clearMessage("ERR READ_ONLY") == "Set ble_console=2 to apply")
        #expect(CrashReply.clearMessage("ERR FOO") == "ERR FOO")
    }

    @Test func commandLines() {
        #expect(ConsoleCommand.crash.line == "CRASH")
        #expect(ConsoleCommand.crashClear.line == "CRASH CLEAR")
    }

    @Test func reportHoldsTheCrashSection() throws {
        let reply = try CrashReply.parse(lines: Self.fixtureLines())
        let text = DiagnosticsReport.build(appVersion: "1.0", link: .usb, includeNames: false, sections: [], crash: reply)
        #expect(text.contains("\n## CRASH\nCrash: loopTask pc 400d1234 cause 29\nBacktrace: 400d1234, 400d5678, 40081abc\n"))
        #expect(!DiagnosticsReport.build(appVersion: "1.0", link: .usb, includeNames: false, sections: []).contains("## CRASH"))
    }
}
