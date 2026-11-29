import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct VerifyReplyTests {
    static func fixtureLines() throws -> [String] {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("tests/fixtures/verify_reply_sample.txt")
        return try String(contentsOf: url, encoding: .utf8).split(separator: "\n").map(String.init)
            .filter { !$0.hasPrefix("CRC32") }
    }

    @Test func parsesRecordedReply() throws {
        let reply = try VerifyReply.parse(lines: Self.fixtureLines())
        #expect(reply == VerifyReply(name: "climate_v6_202611.csv", rows: 5, bad: 2, firstBad: 4))
        #expect(reply.hasBadRows)
    }

    @Test func parsesFirstBadDashAsNil() throws {
        let reply = try VerifyReply.parse(lines: ["VERIFY name=daily_v7_2026.csv rows=12 bad=0 first_bad=--"])
        #expect(reply == VerifyReply(name: "daily_v7_2026.csv", rows: 12, bad: 0, firstBad: nil))
        #expect(!reply.hasBadRows)
    }

    @Test func rejectsBadNumbersAndFields() {
        let bad = [
            "VERIFY name=climate_v6_202611.csv rows=x bad=0 first_bad=--",
            "VERIFY name=climate_v6_202611.csv rows=5 bad=-1 first_bad=--",
            "VERIFY name=climate_v6_202611.csv rows=5 bad=0 first_bad=y",
            "VERIFY name=climate_v6_202611.csv rows=5 bad=0",
            "VERIFY name=../x.csv rows=5 bad=0 first_bad=--",
            "VERIFY name=climate_v6_202611.csv rows=5 bad=0 first_bad=0",
        ]
        for line in bad {
            #expect(throws: ParseError.self, "\(line)") { try VerifyReply.parse(lines: [line]) }
        }
        #expect(throws: ParseError.self) { try VerifyReply.parse(lines: []) }
        #expect(throws: ParseError.self) { try VerifyReply.parse(lines: ["VERIFY name=daily_v7_2026.csv rows=1 bad=0 first_bad=--", "extra"]) }
    }

    @Test func buildsVerifyCommandOnlyForValidNames() {
        #expect(ConsoleCommand.verify("climate_v6_202611.csv").line == "VERIFY climate_v6_202611.csv")
        #expect(ConsoleCommand.verify("../evil.csv").line == nil)
    }

    @Test func planSendsOneVerifyForEachListedFile() {
        let files = [
            LogFile(name: "climate_v6_202611.csv", bytes: 100),
            LogFile(name: "daily_v7_2026.csv", bytes: 9),
            LogFile(name: "events_v1_2026.csv", bytes: 0),
        ]
        #expect(LogArchive.verifyCommands(for: files) == [
            .verify("climate_v6_202611.csv"), .verify("daily_v7_2026.csv"), .verify("events_v1_2026.csv"),
        ])
        #expect(LogArchive.verifyCommands(for: []).isEmpty)
    }

    @Test func checkTextMarksBadFiles() {
        let bad = ArchiveCheck.done(VerifyReply(name: "daily_v7_2026.csv", rows: 5, bad: 2, firstBad: 4))
        #expect(bad.text == "5 rows, 2 bad, first bad line 4")
        #expect(bad.isBad)
        let good = ArchiveCheck.done(VerifyReply(name: "daily_v7_2026.csv", rows: 5, bad: 0, firstBad: nil))
        #expect(good.text == "5 rows, OK")
        #expect(!good.isBad)
        #expect(ArchiveCheck.failed("ERR NO_CARD").text == "not checked: ERR NO_CARD")
    }

    @Test func rejectsInconsistentBadCounts() {
        #expect(throws: ParseError.self) { try VerifyReply.parse(lines: ["VERIFY name=daily_v7_2026.csv rows=5 bad=2 first_bad=--"]) }
        #expect(throws: ParseError.self) { try VerifyReply.parse(lines: ["VERIFY name=daily_v7_2026.csv rows=5 bad=0 first_bad=3"]) }
    }

    @Test func onlyFileErrorsKeepTheRunGoing() {
        #expect(!VerifyReply.errorEndsRun("ERR NO_FILE"))
        #expect(!VerifyReply.errorEndsRun("ERR READ_FAILED"))
        #expect(VerifyReply.errorEndsRun("ERR NO_CARD"))
        #expect(VerifyReply.errorEndsRun("ERR NOT_OVER_BLE"))
        #expect(VerifyReply.errorEndsRun("ERR BAD_ARG"))
    }

    @Test func verifyWaitsLongerThanTheDefault() {
        #expect(SlotAssignment.timeoutSeconds(for: .verify("daily_v7_2026.csv")) == SlotAssignment.verifyTimeoutSeconds)
        #expect(SlotAssignment.verifyTimeoutSeconds > SlotAssignment.defaultTimeoutSeconds)
    }
}
