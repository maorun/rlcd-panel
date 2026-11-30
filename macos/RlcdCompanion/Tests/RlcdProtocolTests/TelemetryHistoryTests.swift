import Foundation
import Testing
@testable import RlcdProtocol

struct TelemetryHistoryTests {
    private let t0 = Date(timeIntervalSince1970: 1_800_000_000)

    private func frame(page: Int = 0, temp: Double? = 21.5, tile: Int = 0) -> TelemetryFrame {
        var tiles = (0..<TelemetryFrame.tileCount).map { _ in TelemetryTile(temperatureC: nil, humidityPct: nil) }
        if let temp { tiles[tile] = TelemetryTile(temperatureC: temp, humidityPct: 45.5) }
        return TelemetryFrame(sequence: 1, cellPercent: 80, alerts: [], tiles: tiles, page: page)
    }

    private func tempFile() -> URL {
        FileManager.default.temporaryDirectory
            .appendingPathComponent("rlcd-hist-\(UUID().uuidString)", isDirectory: true)
            .appendingPathComponent("telemetry_history.json")
    }

    @Test func fifteenMinuteGate() {
        var h = TelemetryHistory()
        let r1 = h.record(frame(), at: t0)
        #expect(r1)
        let r2 = h.record(frame(), at: t0.addingTimeInterval(14 * 60 + 59))
        #expect(!r2)
        let r3 = h.record(frame(), at: t0.addingTimeInterval(15 * 60))
        #expect(r3)
        #expect(h.samples(forTile: 0).count == 2)
    }

    @Test func gateRunsForEachTile() {
        var h = TelemetryHistory()
        _ = h.record(frame(tile: 0), at: t0)
        let r4 = h.record(frame(tile: 1), at: t0.addingTimeInterval(60))
        #expect(r4)
        #expect(h.samples(forTile: 1).count == 1)
    }

    @Test func dropsSamplesOlderThanSevenDays() {
        var h = TelemetryHistory()
        _ = h.record(frame(temp: 10), at: t0)
        _ = h.record(frame(temp: 11), at: t0.addingTimeInterval(3 * 86_400))
        _ = h.record(frame(temp: 12), at: t0.addingTimeInterval(7 * 86_400 + 1))
        #expect(h.samples.map(\.temperatureC) == [11, 12])
    }

    @Test func clockThatRanBackDropsFutureSamples() {
        var h = TelemetryHistory()
        _ = h.record(frame(temp: 10), at: t0.addingTimeInterval(3_600))
        let r5 = h.record(frame(temp: 11), at: t0)
        #expect(r5)
        #expect(h.samples.map(\.temperatureC) == [11])
    }

    @Test func twoPagesFillTilesZeroToTen() {
        var h = TelemetryHistory()
        _ = h.record(frame(page: 0, tile: 5), at: t0)
        _ = h.record(frame(page: 1, tile: 0), at: t0)
        #expect(h.samples(forTile: 5).count == 1)
        #expect(h.samples(forTile: 6).count == 1)
        #expect(h.samples(forTile: 0).isEmpty)
    }

    @Test func emptyTileGivesNoSample() {
        var h = TelemetryHistory()
        let r6 = h.record(frame(temp: nil), at: t0)
        #expect(!r6)
        #expect(h.samples.isEmpty)
    }

    @Test func corruptFileStartsEmpty() throws {
        let url = tempFile()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data("{not json".utf8).write(to: url)
        #expect(TelemetryHistory.load(from: url, now: t0).samples.isEmpty)
        #expect(TelemetryHistory.load(from: tempFile(), now: t0).samples.isEmpty)
    }

    @Test func storeSavesAndReloadsWithInjectedClock() {
        let url = tempFile()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
        var clock = t0
        let store = TelemetryHistoryStore(url: url, now: { clock })
        let first = store.record(frame())
        #expect(first)
        clock = clock.addingTimeInterval(60)
        let second = store.record(frame())
        #expect(!second)
        let reloaded = TelemetryHistoryStore(url: url, now: { clock })
        #expect(reloaded.history.samples.count == 1)
    }

    @Test func pureClockBackReportsChange() {
        var h = TelemetryHistory()
        _ = h.record(frame(temp: 10), at: t0.addingTimeInterval(3_600))
        _ = h.record(frame(temp: 11, tile: 1), at: t0.addingTimeInterval(3_600))
        // Tile 1 only: tile 0 has no valid reading, so nothing is added but the future samples drop.
        let changed = h.record(frame(temp: nil), at: t0)
        #expect(changed)
        #expect(h.samples.isEmpty)
    }

    @Test func loadDropsFutureAndOldSamples() throws {
        let url = tempFile()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
        var h = TelemetryHistory()
        _ = h.record(frame(temp: 10), at: t0.addingTimeInterval(-8 * 86_400))
        _ = h.record(frame(temp: 11), at: t0.addingTimeInterval(-3_600))
        _ = h.record(frame(temp: 12), at: t0.addingTimeInterval(3_600))
        try h.save(to: url)
        #expect(TelemetryHistory.load(from: url, now: t0).samples.map(\.temperatureC) == [11])
    }

    @Test func loadDropsBadTileIndexAndCapsSampleCount() throws {
        let url = tempFile()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        func sample(_ tile: Int, _ age: TimeInterval) -> TelemetrySample {
            TelemetrySample(time: t0.addingTimeInterval(-age), tile: tile, temperatureC: 20, humidityPct: 50)
        }
        var list = [sample(11, 10), sample(-1, 10)]
        let extra = 5
        for i in 0..<(TelemetryHistory.maxSamples + extra) { list.append(sample(0, TimeInterval(100 + (TelemetryHistory.maxSamples + extra - i)))) }
        struct File: Codable { let samples: [TelemetrySample] }
        try JSONEncoder().encode(File(samples: list)).write(to: url)
        let loaded = TelemetryHistory.load(from: url, now: t0)
        #expect(loaded.samples.allSatisfy { (0..<TelemetryFrame.totalTileCount).contains($0.tile) })
        #expect(loaded.samples.count == TelemetryHistory.maxSamples)
    }
}
