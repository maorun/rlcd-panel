import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct CalibrationAgeLimitTests {
    static func config(_ limit: String?) -> ConfigReply {
        ConfigReply(values: limit.map { ["calib_max_age_d": $0] } ?? [:])
    }

    static func row(_ days: Int?) -> CalibrationAgeRow {
        CalibrationAgeRow(sensor: 1, name: "", date: "2025-01-01", days: days)
    }

    @Test func limitComesFromTheConfig() {
        #expect(Self.config("90").calibMaxAgeDays == 90)
        #expect(Self.config("0").calibMaxAgeDays == 0)
        #expect(Self.config("730").calibMaxAgeDays == 730)
    }

    @Test func missingOrBadKeyKeeps365() {
        #expect(Self.config(nil).calibMaxAgeDays == 365)
        #expect(Self.config("abc").calibMaxAgeDays == 365)
        #expect(Self.config("731").calibMaxAgeDays == 365)
        #expect(Self.config("89").calibMaxAgeDays == 365)
        #expect(Self.config("-1").calibMaxAgeDays == 365)
    }

    @Test func limit90WarnsOnlyAbove90() {
        let limit = Self.config("90").calibMaxAgeDays
        #expect(!Self.row(90).isOld(limitDays: limit))
        #expect(Self.row(91).isOld(limitDays: limit))
    }

    @Test func limit0NeverWarns() {
        let limit = Self.config("0").calibMaxAgeDays
        #expect(!Self.row(9999).isOld(limitDays: limit))
    }

    @Test func missingKeyWarnsAbove365() {
        let limit = Self.config(nil).calibMaxAgeDays
        #expect(!Self.row(365).isOld(limitDays: limit))
        #expect(Self.row(366).isOld(limitDays: limit))
        #expect(Self.row(366).isOld)
    }

    @Test func rowWithoutDaysNeverWarns() {
        #expect(!Self.row(nil).isOld(limitDays: 90))
    }

    @Test func noticeFollowsTheLimit() throws {
        let ok = CalibrationAgeWatchTests.status([1: "OK"])
        let reply = try CalibrationAgeWatchTests.reply([1: ("2026-08-01", 91)])
        let (w90, _) = CalibrationAgeWatchTests.make()
        #expect(w90.due(reply: reply, status: ok, limitDays: 90) == [1])
        let (w0, _) = CalibrationAgeWatchTests.make()
        #expect(w0.due(reply: reply, status: ok, limitDays: 0).isEmpty)
        let (wDefault, _) = CalibrationAgeWatchTests.make()
        #expect(wDefault.due(reply: reply, status: ok).isEmpty)
        let (wEdge, _) = CalibrationAgeWatchTests.make()
        #expect(wEdge.due(reply: reply, status: ok, limitDays: 91).isEmpty)
    }
}
