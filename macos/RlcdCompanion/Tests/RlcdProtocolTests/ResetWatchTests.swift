import Testing
@testable import RlcdProtocol

@Suite struct ResetWatchTests {
    private func reset(_ count: Int?, _ reason: String = "PANIC") -> ResetMetrics {
        ResetMetrics(reason: reason, abnormalCount: count)
    }

    @Test func higherCountGivesNotice() {
        var watch = ResetWatch()
        _ = watch.update(reset: reset(1))
        #expect(watch.update(reset: reset(2, "TASK_WDT")) == "Panel restarted after TASK_WDT")
        #expect(watch.update(reset: reset(2, "TASK_WDT")) == nil)
    }

    @Test func equalCountGivesNoNotice() {
        var watch = ResetWatch()
        _ = watch.update(reset: reset(3))
        #expect(watch.update(reset: reset(3)) == nil)
    }

    @Test func lowerCountGivesNoNoticeAndRebases() {
        var watch = ResetWatch()
        _ = watch.update(reset: reset(5))
        #expect(watch.update(reset: reset(2)) == nil)
        #expect(watch.update(reset: reset(3)) == "Panel restarted after PANIC")
    }

    @Test func firstReadGivesNoNotice() {
        var watch = ResetWatch()
        #expect(watch.update(reset: reset(4)) == nil)
    }

    @Test func dashesGiveNoNoticeAndKeepCount() {
        var watch = ResetWatch()
        _ = watch.update(reset: reset(1))
        #expect(watch.update(reset: reset(nil)) == nil)
        #expect(watch.update(reset: reset(2)) == "Panel restarted after PANIC")
    }

    @Test func missingLineGivesNoNoticeAndKeepsCount() {
        var watch = ResetWatch()
        #expect(watch.update(reset: nil) == nil)
        _ = watch.update(reset: reset(1))
        #expect(watch.update(reset: nil) == nil)
        #expect(watch.update(reset: reset(2, "BROWNOUT")) == "Panel restarted after BROWNOUT")
    }
}
