import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct CalibrationAgeWatchTests {
    final class Clock { var now = Date(timeIntervalSince1970: 1_800_000_000) }

    static func reply(_ rows: [Int: (String?, Int?)]) throws -> CalibrationAgeReply {
        let lines = ["BEGIN CALIB AGE", CalibrationAgeReply.header] + (0..<11).map { i -> String in
            guard let (date, days) = rows[i] else { return "\(i),,," }
            return "\(i),,\(date ?? ""),\(days.map(String.init) ?? "")"
        }
        return try CalibrationAgeReply.parse(lines: lines)
    }

    static func status(_ states: [Int: String]) -> [StatusSensor] {
        states.sorted { $0.key < $1.key }.map {
            StatusSensor(index: $0.key, name: "", temperature: nil, humidity: nil, battery: nil, rssi: nil, ageSeconds: nil, state: $0.value)
        }
    }

    static func make() -> (CalibrationAgeWatch, Clock) {
        let clock = Clock()
        return (CalibrationAgeWatch(store: InMemoryPinStore(), clock: { clock.now }), clock)
    }

    static let old = try! reply([1: ("2025-01-01", 366)])

    @Test func firstNotice() {
        let (w, _) = Self.make()
        #expect(w.due(reply: Self.old, status: Self.status([1: "OK"])) == [1])
    }

    @Test func noNoticeInside30Days() {
        let (w, c) = Self.make()
        _ = w.due(reply: Self.old, status: Self.status([1: "OK"]))
        c.now.addTimeInterval(29 * 86_400)
        #expect(w.due(reply: Self.old, status: Self.status([1: "OK"])).isEmpty)
    }

    @Test func newNoticeAfter30Days() {
        let (w, c) = Self.make()
        _ = w.due(reply: Self.old, status: Self.status([1: "OK"]))
        c.now.addTimeInterval(30 * 86_400)
        #expect(w.due(reply: Self.old, status: Self.status([1: "OK"])) == [1])
        c.now.addTimeInterval(86_400)
        #expect(w.due(reply: Self.old, status: Self.status([1: "OK"])).isEmpty)
    }

    @Test func noNoticeForEmptySlot() {
        let (w, _) = Self.make()
        #expect(w.due(reply: Self.old, status: Self.status([1: "EMPTY"])).isEmpty)
        #expect(w.due(reply: Self.old, status: Self.status([:])).isEmpty)
        #expect(w.due(reply: Self.old, status: nil).isEmpty)
        // an empty slot did not use up the notice
        #expect(w.due(reply: Self.old, status: Self.status([1: "STALE"])) == [1])
    }

    @Test func noNoticeForEmptyDaysOrYoungAge() throws {
        let (w, _) = Self.make()
        let r = try Self.reply([1: ("2026-01-01", nil), 2: (nil, nil), 3: ("2026-01-01", 365)])
        #expect(w.due(reply: r, status: Self.status([1: "OK", 2: "OK", 3: "OK"])).isEmpty)
    }

    @Test func eachSensorKeepsItsOwnDate() throws {
        let (w, c) = Self.make()
        let r = try Self.reply([0: ("2025-01-01", 400), 1: ("2025-01-01", 400)])
        let s = Self.status([0: "OK", 1: "OK"])
        #expect(w.due(reply: r, status: s) == [0, 1])
        c.now.addTimeInterval(31 * 86_400)
        let only1 = Self.status([1: "OK"])
        #expect(w.due(reply: r, status: only1) == [1])
        #expect(w.due(reply: r, status: s) == [0])
    }

    @Test func bodyNamesTheRoom() {
        #expect(CalibrationAgeWatch.notificationBody(sensor: 2, days: 400, config: nil).contains("400 days"))
    }
}
