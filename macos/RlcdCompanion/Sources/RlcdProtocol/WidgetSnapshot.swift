import Foundation

/// One room of the desktop widget. Temperature is always in Celsius.
public struct WidgetRoom: Codable, Equatable, Sendable {
    public let name: String
    public let temperatureC: Double?
    public let humidityPct: Double?

    public init(name: String, temperatureC: Double?, humidityPct: Double?) {
        self.name = name
        self.temperatureC = temperatureC
        self.humidityPct = humidityPct
    }
}

/// Earliest battery change forecast with the name of its sensor (the Wear OS tile shows the same line).
public struct WidgetBatteryForecast: Codable, Equatable, Sendable {
    public let name: String
    public let date: Date

    public init(name: String, date: Date) {
        self.name = name
        self.date = date
    }
}

/// Data the app shares with the WidgetKit extension through the app group: the rooms of the newest
/// telemetry frames, the active alert names and the frame time. The widget reads it only; it starts no
/// BLE scan.
public struct WidgetSnapshot: Codable, Equatable, Sendable {
    /// App group of the app and the widget extension.
    public static let appGroup = "group.com.maorun.rlcd-companion"
    /// File name of the snapshot inside the group container.
    public static let fileName = "widget-snapshot.json"
    /// A snapshot older than this shows `--` (same cutoff as the Wear OS tile and the Android widget).
    public static let maxAgeSeconds: TimeInterval = 35 * 60
    /// Rooms in a snapshot (the medium widget shows up to six).
    public static let maxRooms = 6
    public static let placeholder = "--"

    public let frameTime: Date
    public let rooms: [WidgetRoom]
    public let alertNames: [String]
    public let cellPercent: Int?
    /// `nil` for no forecast and for a snapshot of an older app version (the field is optional in the file).
    public let batteryForecast: WidgetBatteryForecast?

    /// The forecast line shows a date at most this many days ahead.
    public static let forecastWindowDays = 30

    public init(frameTime: Date, rooms: [WidgetRoom], alertNames: [String], cellPercent: Int? = nil, batteryForecast: WidgetBatteryForecast? = nil) {
        self.frameTime = frameTime
        self.rooms = rooms
        self.alertNames = alertNames
        self.cellPercent = cellPercent
        self.batteryForecast = batteryForecast
    }

    /// Builds the snapshot from the merged telemetry frame: each tile with a valid reading in tile order
    /// (onboard first), named by the config (`ClimateCompare.name`), at most `maxRooms`.
    public static func build(frame: TelemetryFrame, config: ConfigReply?, at time: Date, forecast: (sensor: Int, date: Date)? = nil) -> WidgetSnapshot {
        var rooms: [WidgetRoom] = []
        for (i, tile) in frame.tiles.enumerated() where tile.isValid {
            rooms.append(WidgetRoom(name: ClimateCompare.name(sensor: i, config: config), temperatureC: tile.temperatureC, humidityPct: tile.humidityPct))
            if rooms.count == maxRooms { break }
        }
        let battery = forecast.map { WidgetBatteryForecast(name: ClimateCompare.name(sensor: $0.sensor, config: config), date: $0.date) }
        return WidgetSnapshot(frameTime: time, rooms: rooms, alertNames: frame.alerts.names, cellPercent: frame.cellPercent, batteryForecast: battery)
    }

    /// Copy with another forecast; the app keeps the stored forecast until it calculates a new one.
    public func replacingForecast(_ forecast: WidgetBatteryForecast?) -> WidgetSnapshot {
        WidgetSnapshot(frameTime: frameTime, rooms: rooms, alertNames: alertNames, cellPercent: cellPercent, batteryForecast: forecast)
    }

    /// Age of the frame in seconds; a frame time in the future counts as age 0.
    public func age(now: Date) -> TimeInterval { max(0, now.timeIntervalSince(frameTime)) }

    /// First moment at which `isStale` is true; the widget timeline has an entry here, so `--` shows on time.
    public var staleDate: Date { frameTime.addingTimeInterval(Self.maxAgeSeconds + 1) }

    /// Minimum gap between two writes of an unchanged snapshot (the age text then lags by less than this).
    public static let unchangedWriteGapSeconds: TimeInterval = 60

    /// True when `self` equals `previous` in rooms, alerts and cell percent and `previous` is younger than
    /// `unchangedWriteGapSeconds`. The app skips the write then: the BLE frames repeat every second or so.
    public func isRedundant(after previous: WidgetSnapshot?) -> Bool {
        guard let previous else { return false }
        let gap = frameTime.timeIntervalSince(previous.frameTime)
        return gap >= 0 && gap < Self.unchangedWriteGapSeconds
            && rooms == previous.rooms && alertNames == previous.alertNames && cellPercent == previous.cellPercent
            && batteryForecast == previous.batteryForecast
    }

    /// True when the age exceeds `maxAgeSeconds` (exactly 35 minutes is still fresh).
    public func isStale(now: Date) -> Bool { age(now: now) > Self.maxAgeSeconds }

    /// Temperature text of a room: `--` for a stale snapshot or a room without a value.
    public func temperatureText(_ room: WidgetRoom, now: Date) -> String {
        guard !isStale(now: now), let t = room.temperatureC else { return Self.placeholder }
        return String(format: "%.1f°C", t)
    }

    /// Humidity text of a room: `--` for a stale snapshot or a room without a value.
    public func humidityText(_ room: WidgetRoom, now: Date) -> String {
        guard !isStale(now: now), let h = room.humidityPct else { return Self.placeholder }
        return String(format: "%.0f%%", h)
    }

    /// Alert names to show: none for a stale snapshot.
    public func visibleAlerts(now: Date) -> [String] { isStale(now: now) ? [] : alertNames }

    /// `Battery: <name> <date>` (date `YYYY-MM-DD`, panel time) when the forecast date is at most 30 days ahead.
    /// A date more than 1 day in the past counts as old. `nil` for a missing forecast (same rules as the Wear OS tile).
    public func batteryLine(now: Date) -> String? {
        guard let forecast = batteryForecast else { return nil }
        let ahead = forecast.date.timeIntervalSince(now)
        guard ahead >= -86_400, ahead <= Double(Self.forecastWindowDays) * 86_400,
              let text = PanelClock.format(date: forecast.date) else { return nil }
        return "Battery: \(forecast.name) \(text.prefix(10))"
    }

    /// Age text such as `3 min` or `2 h`; empty for a snapshot below one minute.
    public func ageText(now: Date) -> String {
        let minutes = Int(age(now: now) / 60)
        if minutes < 1 { return "" }
        if minutes < 60 { return "\(minutes) min" }
        return "\(minutes / 60) h"
    }

    // MARK: Coding

    private static func makeEncoder() -> JSONEncoder {
        let e = JSONEncoder()
        e.dateEncodingStrategy = .iso8601
        e.outputFormatting = [.sortedKeys]
        return e
    }

    private static func makeDecoder() -> JSONDecoder {
        let d = JSONDecoder()
        d.dateDecodingStrategy = .iso8601
        return d
    }

    public func encoded() throws -> Data { try Self.makeEncoder().encode(self) }

    /// Throws for malformed data. The widget then shows `--`.
    public static func decode(_ data: Data) throws -> WidgetSnapshot {
        try makeDecoder().decode(WidgetSnapshot.self, from: data)
    }
}

/// Reads and writes the snapshot file. The directory is injected, so tests use a temporary folder and the
/// app and the widget use the app group container.
public struct WidgetSnapshotStore: Sendable {
    public let directory: URL

    public init(directory: URL) { self.directory = directory }

    /// Store in the app group container; `nil` when macOS gives no container URL. An unsandboxed ad-hoc app still
    /// gets a URL, but the sandboxed widget cannot read it without the app group entitlement.
    public static func appGroupStore(fileManager: FileManager = .default) -> WidgetSnapshotStore? {
        fileManager.containerURL(forSecurityApplicationGroupIdentifier: WidgetSnapshot.appGroup).map { WidgetSnapshotStore(directory: $0) }
    }

    var fileURL: URL { directory.appendingPathComponent(WidgetSnapshot.fileName) }

    /// Writes atomically, so the widget never reads a half file.
    public func write(_ snapshot: WidgetSnapshot) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try snapshot.encoded().write(to: fileURL, options: .atomic)
    }

    /// `nil` for a missing or unreadable file.
    public func read() -> WidgetSnapshot? {
        guard let data = try? Data(contentsOf: fileURL) else { return nil }
        return try? WidgetSnapshot.decode(data)
    }
}
