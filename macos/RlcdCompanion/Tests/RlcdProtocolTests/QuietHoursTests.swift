import Testing
@testable import RlcdProtocol

struct QuietHoursTests {
    @Test func overnightWindowIncludesStartAndExcludesEnd() {
        let window = QuietHoursWindow(startHour: 22, endHour: 7)
        #expect(!window.isActive(hour: 21))
        #expect(window.isActive(hour: 22))
        #expect(window.isActive(hour: 0))
        #expect(window.isActive(hour: 6))
        #expect(!window.isActive(hour: 7))
        #expect(!window.isActive(hour: 12))
        #expect(window.summaryText == "22:00–07:00")
    }

    @Test func daytimeWindowIncludesStartAndExcludesEnd() {
        let window = QuietHoursWindow(startHour: 9, endHour: 17)
        #expect(!window.isActive(hour: 8))
        #expect(window.isActive(hour: 9))
        #expect(window.isActive(hour: 16))
        #expect(!window.isActive(hour: 17))
    }

    @Test func equalBoundsOrInvalidHoursDisableQuietHours() {
        let off = QuietHoursWindow(startHour: 22, endHour: 22)
        #expect(!off.isActive(hour: 22))
        #expect(off.summaryText == "Off")
        #expect(!QuietHoursWindow(startHour: 22, endHour: 7).isActive(hour: -1))
        #expect(!QuietHoursWindow(startHour: 22, endHour: 7).isActive(hour: 24))
        #expect(!QuietHoursWindow(startHour: 24, endHour: 7).isActive(hour: 22))
    }

    @Test func configReplyParsesQuietHoursWithDefaults() {
        let empty = ConfigReply(values: [:])
        #expect(empty.quietHours == QuietHoursWindow(startHour: 22, endHour: 7))

        let custom = ConfigReply(values: ["quiet_hours_start_hour": "21", "quiet_hours_end_hour": "6"])
        #expect(custom.quietHours == QuietHoursWindow(startHour: 21, endHour: 6))

        let invalid = ConfigReply(values: ["quiet_hours_start_hour": "25", "quiet_hours_end_hour": "abc"])
        #expect(invalid.quietHours == QuietHoursWindow(startHour: 22, endHour: 7))
    }
}
