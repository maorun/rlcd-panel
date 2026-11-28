import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct CalibrationAgeTests {
    static let head = ["BEGIN CALIB AGE", CalibrationAgeReply.header]

    static func rows(_ first: [String]) -> [String] {
        first + (first.count..<11).map { "\($0),,," }
    }

    static func fixtureLines() throws -> [String] {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("tests/fixtures/calib_age_reply_sample.txt")
        return try String(contentsOf: url, encoding: .utf8).split(separator: "\n").map(String.init)
            .filter { !$0.hasPrefix("CRC32") }
    }

    @Test func parsesFixture() throws {
        let r = try CalibrationAgeReply.parse(lines: try Self.fixtureLines())
        #expect(r.rows.count == 11)
        #expect(r.rows[0] == CalibrationAgeRow(sensor: 0, name: "Hall", date: "2026-11-20", days: 8))
        #expect(r.rows[1] == CalibrationAgeRow(sensor: 1, name: "Cellar", date: "2026-11-28", days: 0))
        #expect(r.rows[2] == CalibrationAgeRow(sensor: 2, name: "", date: "2025-11-27", days: 366))
        #expect(r.rows[3] == CalibrationAgeRow(sensor: 3, name: "", date: nil, days: nil))
        #expect(r.rows[3].text == "Calibration date unknown")
    }

    @Test func textAndWarning() throws {
        let r = try CalibrationAgeReply.parse(lines: try Self.fixtureLines())
        #expect(r.rows[0].text == "Calibrated 8 days ago" && !r.rows[0].isOld)
        #expect(r.rows[1].text == "Calibrated today" && !r.rows[1].isOld)
        #expect(r.rows[2].text == "Calibrated 366 days ago" && r.rows[2].isOld)
        #expect(CalibrationAgeRow(sensor: 1, name: "", date: "2026-11-27", days: 1).text == "Calibrated 1 day ago")
        // 365 days is no warning, 366 is
        #expect(!CalibrationAgeRow(sensor: 1, name: "", date: "2025-11-28", days: 365).isOld)
        // a date without a day count (untrusted panel clock)
        let noDays = CalibrationAgeRow(sensor: 1, name: "", date: "2026-11-27", days: nil)
        #expect(noDays.text == "Calibrated on 2026-11-27" && !noDays.isOld)
    }

    @Test func rejectsBadReplies() throws {
        let good = Self.rows(["0,Hall,2026-11-20,8"])
        #expect(try CalibrationAgeReply.parse(lines: Self.head + good).rows.count == 11)
        #expect(throws: ParseError.self) { try CalibrationAgeReply.parse(lines: Array(good)) } // no head
        #expect(throws: ParseError.self) { try CalibrationAgeReply.parse(lines: ["BEGIN CALIB AGE", "sensor,date"] + good) }
        for bad in ["0,Hall,2026-11-20", "0,Hall,2026-11-20,8,1", "1,Hall,2026-11-20,8", "0,Hall,2026-13-20,8",
                    "0,Hall,2026-02-30,8", "0,Hall,2026-1-20,8", "0,Hall,,8", "0,Hall,2026-11-20,-1", "0,Hall,2026-11-20,08",
                    "0,Hall,2026-11-20,x", "00,Hall,2026-11-20,8", "0,Hall,2026-11-20,1234567"] {
            #expect(throws: ParseError.self) { try CalibrationAgeReply.parse(lines: Self.head + Self.rows([bad])) }
        }
        // a leap day is a real date
        #expect(try CalibrationAgeReply.parse(lines: Self.head + Self.rows(["0,,2028-02-29,1"])).rows[0].date == "2028-02-29")
        // too few rows
        #expect(throws: ParseError.self) { try CalibrationAgeReply.parse(lines: Self.head + good.dropLast()) }
        // a repeated sensor
        #expect(throws: ParseError.self) {
            try CalibrationAgeReply.parse(lines: Self.head + ["0,,,", "0,,,"] + (2..<11).map { "\($0),,," })
        }
    }

    @Test func commandText() {
        #expect(ConsoleCommand.calibAge.line == "CALIB AGE")
    }
}
