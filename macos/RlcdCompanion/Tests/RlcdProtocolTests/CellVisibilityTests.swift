import Foundation
import Testing
@testable import RlcdProtocol

struct CellVisibilityTests {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    private func frame(seq: UInt8, cell: Int?) -> TelemetryFrame {
        let tiles = (0..<TelemetryFrame.tileCount).map { _ in TelemetryTile(temperatureC: 20, humidityPct: 50) }
        return TelemetryFrame(sequence: seq, cellPercent: cell, alerts: AlertMask(rawValue: 0), tiles: tiles)
    }

    @Test func unknownOnlyFramesHideTheField() {
        var log = TelemetryLog()
        log.add(frame(seq: 1, cell: nil), at: now.addingTimeInterval(-7200))
        log.add(frame(seq: 2, cell: nil), at: now)
        #expect(log.lastKnownCellTime == nil)
        #expect(!CellVisibility.isVisible(currentCell: nil, lastKnown: log.lastKnownCellTime, now: now))
    }

    @Test func mixedSeriesKeepsTheFieldForTwentyFourHours() {
        var log = TelemetryLog()
        let known = now.addingTimeInterval(-3600)
        log.add(frame(seq: 1, cell: 70), at: known)
        log.add(frame(seq: 2, cell: nil), at: now)
        #expect(log.lastKnownCellTime == known)
        #expect(CellVisibility.isVisible(currentCell: nil, lastKnown: log.lastKnownCellTime, now: now))
        let later = now.addingTimeInterval(24 * 3600)
        #expect(!CellVisibility.isVisible(currentCell: nil, lastKnown: log.lastKnownCellTime, now: later))
    }

    @Test func knownValueShowsTheFieldAgain() {
        #expect(CellVisibility.isVisible(currentCell: 55, lastKnown: nil, now: now))
    }

    @Test func windowBoundaryIsInclusive() {
        let known = now.addingTimeInterval(-CellVisibility.window)
        #expect(CellVisibility.isVisible(currentCell: nil, lastKnown: known, now: now))
        #expect(!CellVisibility.isVisible(currentCell: nil, lastKnown: known, now: now.addingTimeInterval(0.001)))
    }
}
