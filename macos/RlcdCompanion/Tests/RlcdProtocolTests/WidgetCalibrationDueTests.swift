import Foundation
import Testing
@testable import RlcdProtocol

struct WidgetCalibrationDueTests {
    private static let t0 = Date(timeIntervalSince1970: 1_800_000_000)

    private static func row(_ sensor: Int, _ name: String, days: Int?) -> CalibrationAgeRow {
        CalibrationAgeRow(sensor: sensor, name: name, date: days == nil ? nil : "2026-01-01", days: days)
    }

    private static func snapshot(due: WidgetCalibrationDue?) -> WidgetSnapshot {
        WidgetSnapshot(frameTime: t0, rooms: [], alertNames: [], calibrationDue: due)
    }

    @Test func oldestDueSensorWins() {
        let rows = [Self.row(0, "Hall", days: 400), Self.row(1, "Cellar", days: 700), Self.row(2, "Bath", days: 100)]
        let due = WidgetCalibrationDue.oldest(rows: rows, limitDays: 365, config: nil, at: Self.t0)
        #expect(due == WidgetCalibrationDue(name: "Cellar", days: 700, readAt: Self.t0))
        #expect(Self.snapshot(due: due).calibrationLine(now: Self.t0) == "Calibrate: Cellar")
    }

    @Test func noDueSensorGivesNoLine() {
        let rows = [Self.row(0, "Hall", days: 365), Self.row(1, "Cellar", days: 10), Self.row(2, "", days: nil)]
        let due = WidgetCalibrationDue.oldest(rows: rows, limitDays: 365, config: nil, at: Self.t0)
        #expect(due == nil)
        #expect(Self.snapshot(due: due).calibrationLine(now: Self.t0) == nil)
    }

    @Test func limitZeroGivesNoLine() {
        let rows = [Self.row(0, "Hall", days: 5000)]
        #expect(WidgetCalibrationDue.oldest(rows: rows, limitDays: 0, config: nil, at: Self.t0) == nil)
    }

    @Test func unnamedRowUsesDefaultTileName() {
        let due = WidgetCalibrationDue.oldest(rows: [Self.row(2, "", days: 500)], limitDays: 365, config: nil, at: Self.t0)
        #expect(due?.name == "s2")
    }

    @Test func configNameIsUsedForAnUnnamedRow() {
        let config = ConfigReply(values: ["slot1_mac": "AA:BB:CC:DD:EE:01", "slot1_name": "Kitchen"])
        let due = WidgetCalibrationDue.oldest(rows: [Self.row(1, "", days: 500)], limitDays: 365, config: config, at: Self.t0)
        #expect(due?.name == "Kitchen")
    }

    @Test func tieGoesToTheLowestSensor() {
        let rows = [Self.row(1, "Cellar", days: 500), Self.row(3, "Attic", days: 500)]
        #expect(WidgetCalibrationDue.oldest(rows: rows, limitDays: 365, config: nil, at: Self.t0)?.name == "Cellar")
    }

    @Test func missingReplyAndOldReplyGiveNoLine() {
        #expect(Self.snapshot(due: nil).calibrationLine(now: Self.t0) == nil)
        let due = WidgetCalibrationDue(name: "Hall", days: 400, readAt: Self.t0)
        let s = Self.snapshot(due: due)
        #expect(s.calibrationLine(now: Self.t0.addingTimeInterval(7 * 86_400)) == "Calibrate: Hall")
        #expect(s.calibrationLine(now: Self.t0.addingTimeInterval(7 * 86_400 + 1)) == nil)
        #expect(s.calibrationLine(now: Self.t0.addingTimeInterval(-1)) == nil)
    }

    @Test func oldSnapshotWithoutFieldDecodes() throws {
        let old = Data(#"{"alertNames":[],"frameTime":"2027-01-15T08:00:00Z","rooms":[]}"#.utf8)
        let decoded = try WidgetSnapshot.decode(old)
        #expect(decoded.calibrationDue == nil)
        #expect(decoded.calibrationLine(now: Self.t0) == nil)
    }

    @Test func roundTripRedundancyAndReplace() throws {
        let due = WidgetCalibrationDue(name: "Hall", days: 400, readAt: Self.t0)
        let s = Self.snapshot(due: due)
        #expect(try WidgetSnapshot.decode(s.encoded()) == s)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("widget-cal-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = WidgetSnapshotStore(directory: dir)
        try store.write(s)
        #expect(store.read() == s)
        #expect(!Self.snapshot(due: nil).isRedundant(after: s))
        #expect(Self.snapshot(due: due).isRedundant(after: s))
        let forecast = WidgetBatteryForecast(name: "Bath", date: Self.t0)
        #expect(s.replacingForecast(forecast).calibrationDue == due)
        #expect(s.replacingCalibrationDue(nil).calibrationDue == nil)
    }

    @Test func buildCarriesTheDueEntry() {
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: AlertMask(rawValue: 0), tiles: [])
        let due = WidgetCalibrationDue(name: "Hall", days: 400, readAt: Self.t0)
        #expect(WidgetSnapshot.build(frame: frame, config: nil, at: Self.t0, calibrationDue: due).calibrationDue == due)
    }
}
