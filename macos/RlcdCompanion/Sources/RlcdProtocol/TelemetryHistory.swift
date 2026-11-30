import Foundation

/// One stored sample of one tile. Temperature is Celsius; a missing value is `nil`.
public struct TelemetrySample: Equatable, Codable {
    public let time: Date
    /// Tile index 0 to 10 (0 onboard, 1 to 10 slots).
    public let tile: Int
    public let temperatureC: Double?
    public let humidityPct: Double?
}

/// Seven days of telemetry with one sample each 15 minutes for each tile of both frame pages.
public struct TelemetryHistory: Equatable, Codable {
    public static let interval: TimeInterval = 15 * 60
    public static let maxAge: TimeInterval = 7 * 86_400
    /// Hard limit of stored samples: 11 tiles, 4 samples each hour, 7 days.
    public static let maxSamples = TelemetryFrame.totalTileCount * 4 * 24 * 7

    public private(set) var samples: [TelemetrySample] = []

    public init() {}

    /// Adds a sample for each valid tile of the frame page whose last sample is at least 15 minutes old.
    /// A sample from the future (the clock ran back) drops out first, so the gate cannot stay shut.
    /// Returns `true` when the samples changed (a sample was added or a future sample dropped).
    @discardableResult
    public mutating func record(_ frame: TelemetryFrame, at time: Date) -> Bool {
        let before = samples.count
        samples.removeAll { $0.time > time }
        var added = samples.count != before
        let offset = frame.page * TelemetryFrame.tileCount
        for (i, tile) in frame.tiles.enumerated() {
            let index = offset + i
            guard index < TelemetryFrame.totalTileCount, tile.isValid else { continue }
            if let last = samples.last(where: { $0.tile == index }), time.timeIntervalSince(last.time) < Self.interval {
                continue
            }
            samples.append(TelemetrySample(time: time, tile: index, temperatureC: tile.temperatureC, humidityPct: tile.humidityPct))
            added = true
        }
        prune(now: time)
        return added
    }

    public mutating func prune(now: Date) {
        let limit = now.addingTimeInterval(-Self.maxAge)
        samples.removeAll { $0.time < limit }
    }

    /// The samples of one tile, oldest first.
    public func samples(forTile tile: Int) -> [TelemetrySample] {
        samples.filter { $0.tile == tile }
    }

    /// A missing or corrupt file gives an empty history. Samples with a bad tile index drop out.
    public static func load(from url: URL, now: Date = Date()) -> TelemetryHistory {
        guard let data = try? Data(contentsOf: url),
              var history = try? JSONDecoder().decode(TelemetryHistory.self, from: data) else { return TelemetryHistory() }
        history.samples.removeAll { !(0..<TelemetryFrame.totalTileCount).contains($0.tile) }
        history.samples.removeAll { $0.time > now }
        history.prune(now: now)
        if history.samples.count > maxSamples { history.samples.removeFirst(history.samples.count - maxSamples) }
        return history
    }

    /// Writes through a temporary file and a rename.
    public func save(to url: URL) throws {
        let fm = FileManager.default
        try fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let tmp = URL(fileURLWithPath: url.path + ".tmp")
        do {
            try JSONEncoder().encode(self).write(to: tmp)
            if fm.fileExists(atPath: url.path) {
                _ = try fm.replaceItemAt(url, withItemAt: tmp)
            } else {
                try fm.moveItem(at: tmp, to: url)
            }
        } catch {
            try? fm.removeItem(at: tmp)
            throw error
        }
    }

    public static func defaultURL() -> URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("RlcdCompanion", isDirectory: true)
            .appendingPathComponent("telemetry_history.json")
    }
}

/// Holds the history and writes the file after each added sample.
public final class TelemetryHistoryStore {
    public private(set) var history: TelemetryHistory
    private let url: URL
    private let now: () -> Date

    public init(url: URL = TelemetryHistory.defaultURL(), now: @escaping () -> Date = Date.init) {
        self.url = url
        self.now = now
        history = TelemetryHistory.load(from: url, now: now())
    }

    /// Returns `true` when the frame added a sample.
    @discardableResult
    public func record(_ frame: TelemetryFrame) -> Bool {
        guard history.record(frame, at: now()) else { return false }
        try? history.save(to: url)
        return true
    }
}
