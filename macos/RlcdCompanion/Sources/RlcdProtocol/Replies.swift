import Foundation

public enum ParseError: Error, Equatable {
    case missingLine(String)
    case badLine(String)
}

private func fields(_ line: String) -> [String: String] {
    var out: [String: String] = [:]
    for part in line.split(separator: " ").dropFirst() {
        if let eq = part.firstIndex(of: "=") {
            out[String(part[..<eq])] = String(part[part.index(after: eq)...])
        }
    }
    return out
}

private func number(_ s: String?) -> Double? {
    guard let s, s != "--", !s.isEmpty else { return nil }
    return Double(s)
}

func sourceFormat(_ s: String?) -> String? {
    guard let s, s != "--", !s.isEmpty else { return nil }
    return s
}

/// Trend of a 24-hour history (`temp_trend=` and `rh_trend=` of the `SENSOR` line).
public enum SensorTrend: String, Equatable {
    case rise = "RISE"
    case fall = "FALL"
    case steady = "STEADY"

    /// Arrow up, arrow down or a dash.
    public var symbol: String {
        switch self {
        case .rise: return "↑"
        case .fall: return "↓"
        case .steady: return "–"
        }
    }

    /// `nil` for a missing field and `--`; `ParseError.badLine` for another text.
    static func parse(_ value: String?, line: String) throws -> SensorTrend? {
        guard let value, value != "--" else { return nil }
        guard let trend = SensorTrend(rawValue: value) else { throw ParseError.badLine(line) }
        return trend
    }
}

/// `SENSOR <index> <name> temp=<C> rh=<%RH> bat=<%> rssi=<dBm> age=<s> state=<...> format=<...> mac=<...> mold_h=<N|--> ... dry_h=<N|--> heat_h=<N|-->`.
public struct StatusSensor: Equatable {
    public let index: Int
    public let name: String
    public let temperature: Double?
    public let humidity: Double?
    public let battery: Double?
    public let rssi: Double?
    public let ageSeconds: Double?
    public let state: String
    /// `format=` of the `SENSOR` line (`SHTC3`, `WOIO`, ...); `nil` for a missing field, `--` or an empty text.
    public let format: String?
    /// `mac=` of the `SENSOR` line; `nil` for a missing field, `--` or an empty text.
    public let mac: String?
    /// `mold_h=` of the `SENSOR` line: hourly samples above `mold_alert_limit_rh`; `nil` for `--` and a missing field.
    public let moldHours: Int?
    /// `dry_h=` of the `SENSOR` line: hourly samples at or below `dry_alert_limit_rh`; `nil` for `--` and a missing field.
    public let dryHours: Int?
    /// `heat_h=` of the `SENSOR` line: hourly pairs at or above `heat_alert_limit_c` (feels-like); `nil` for `--` and a missing field.
    public let heatHours: Int?
    /// `temp_trend=` of the `SENSOR` line; `nil` for `--` and a missing field.
    public let temperatureTrend: SensorTrend?
    /// `rh_trend=` of the `SENSOR` line; `nil` for `--` and a missing field.
    public let humidityTrend: SensorTrend?

    public init(
        index: Int,
        name: String,
        temperature: Double?,
        humidity: Double?,
        battery: Double?,
        rssi: Double?,
        ageSeconds: Double?,
        state: String,
        format: String? = nil,
        mac: String? = nil,
        moldHours: Int? = nil,
        dryHours: Int? = nil,
        heatHours: Int? = nil,
        temperatureTrend: SensorTrend? = nil,
        humidityTrend: SensorTrend? = nil
    ) {
        self.index = index
        self.name = name
        self.temperature = temperature
        self.humidity = humidity
        self.battery = battery
        self.rssi = rssi
        self.ageSeconds = ageSeconds
        self.state = state
        self.format = format
        self.mac = mac
        self.moldHours = moldHours
        self.dryHours = dryHours
        self.heatHours = heatHours
        self.temperatureTrend = temperatureTrend
        self.humidityTrend = humidityTrend
    }

    /// The protocol source badge of `format`, `nil` without a known format.
    public var badge: String? { SensorHealth.badge(forFormat: format) }

    /// `Heat <N> h` with a warning symbol above 0 hours; `nil` without a value.
    public var heatText: String? { heatHours.map { "Heat \($0) h" + ($0 > 0 ? " ⚠" : "") } }
}

/// Parsed `STATUS` reply. Unknown lines are kept in `otherLines`, so a newer firmware does not break the parser.
public struct StatusReply: Equatable {
    public let sensors: [StatusSensor]
    public let sdStatus: String?
    /// `free_mb=<N|-->` of the `SD` line: free card space in MB; `nil` for `--` and for older firmware.
    public let sdFreeMb: Int?
    public let resetReason: String?
    public let powerSource: String?
    public let cellVolts: Double?
    public let cellPercent: Double?
    public let alertMask: UInt8
    public let muted: Bool
    /// Acknowledged alert bits (`acked=<hex>` of the `POWER` line, 0 for older firmware).
    public let ackedMask: UInt8
    /// Lines in the reply that this parser does not read in full (SHTC3, BLE, RUNTIME, ...), by first word. `RESET` is also here: `resetReason` reads only the reason, `DiagnosticsReply` reads the abnormal count.
    public let otherLines: [String: String]
    /// The raw `SENSOR` lines in reply order, for the strict parser of `SensorHealth`.
    public let sensorLines: [String]

    public var isUsbPower: Bool { powerSource == "USB" }

    public static func parse(lines: [String]) throws -> StatusReply {
        var sensors: [StatusSensor] = []
        var sd: String?
        var sdFree: Int?
        var reset: String?
        var src: String?
        var volts: Double?
        var pct: Double?
        var mask: UInt8?
        var muted = false
        var acked: UInt8 = 0
        var other: [String: String] = [:]
        var sensorLines: [String] = []
        for line in lines {
            let words = line.split(separator: " ", omittingEmptySubsequences: true)
            guard let head = words.first else { continue }
            let f = fields(line)
            switch head {
            case "SENSOR":
                sensorLines.append(line)
                guard words.count >= 3, let idx = Int(words[1]) else { throw ParseError.badLine(line) }
                // `--` and a missing field give nil; a bad or negative number throws.
                func hours(_ key: String) throws -> Int? {
                    guard let v = f[key], v != "--" else { return nil }
                    guard let n = Int(v), n >= 0 else { throw ParseError.badLine(line) }
                    return n
                }
                let moldHours = try hours("mold_h")
                let dryHours = try hours("dry_h")
                let heatHours = try hours("heat_h")
                sensors.append(StatusSensor(
                    index: idx, name: String(words[2]), temperature: number(f["temp"]),
                    humidity: number(f["rh"]), battery: number(f["bat"]), rssi: number(f["rssi"]),
                    ageSeconds: number(f["age"]), state: f["state"] ?? "", format: sourceFormat(f["format"]),
                    mac: sourceFormat(f["mac"]), moldHours: moldHours, dryHours: dryHours, heatHours: heatHours,
                    temperatureTrend: try SensorTrend.parse(f["temp_trend"], line: line),
                    humidityTrend: try SensorTrend.parse(f["rh_trend"], line: line)))
            case "SD":
                sd = f["status"]
                if let v = f["free_mb"], v != "--" {
                    guard let mb = Int(v) else { throw ParseError.badLine(line) }
                    sdFree = mb
                }
            case "RESET":
                reset = f["reason"]
                other["RESET"] = line // `DiagnosticsReply` reads the abnormal count
            case "POWER":
                src = f["src"]
                volts = number(f["v"])
                pct = number(f["pct"])
                guard let m = f["alerts"].flatMap({ UInt8($0, radix: 16) }) else { throw ParseError.badLine(line) }
                mask = m
                muted = f["muted"] == "1"
                if let a = f["acked"] {
                    guard let value = UInt8(a, radix: 16) else { throw ParseError.badLine(line) }
                    acked = value
                }
            default:
                other[String(head)] = line
            }
        }
        guard let mask else { throw ParseError.missingLine("POWER") }
        guard !sensors.isEmpty else { throw ParseError.missingLine("SENSOR") }
        return StatusReply(
            sensors: sensors, sdStatus: sd, sdFreeMb: sdFree, resetReason: reset, powerSource: src, cellVolts: volts,
            cellPercent: pct, alertMask: mask, muted: muted, ackedMask: acked, otherLines: other, sensorLines: sensorLines)
    }
}

/// Parsed `VERSION` reply: `VERSION fw=<version> git=<hash> core=<core> state=<version> built=<timestamp>`.
public struct VersionReply: Equatable {
    public let firmware: String
    public let git: String
    public let core: String
    public let state: String
    /// Build time as the panel reports it (`unknown` when the build has none).
    public let built: String

    /// `lines` hold the `VERSION` line (the lines before the `CRC32` line).
    public static func parse(lines: [String]) throws -> VersionReply {
        guard let line = lines.first(where: { $0.hasPrefix("VERSION ") }) else { throw ParseError.missingLine("VERSION") }
        let f = fields(line)
        guard let fw = f["fw"], let git = f["git"], let core = f["core"], let state = f["state"], let built = f["built"],
              !fw.isEmpty, !git.isEmpty, !core.isEmpty, !state.isEmpty, !built.isEmpty else { throw ParseError.badLine(line) }
        return VersionReply(firmware: fw, git: git, core: core, state: state, built: built)
    }
}

/// Parsed `TIME` reply: `TIME <YYYY-MM-DDTHH:MM:SS> valid=<0|1> osf=<0|1>`.
public struct TimeReply: Equatable {
    public let timeString: String
    public let date: Date?
    public let valid: Bool
    public let osf: Bool

    public init(timeString: String, date: Date?, valid: Bool, osf: Bool) {
        self.timeString = timeString
        self.date = date
        self.valid = valid
        self.osf = osf
    }

    public static func parse(_ line: String) throws -> TimeReply {
        let parts = line.split(separator: " ", omittingEmptySubsequences: true)
        guard parts.count >= 4, parts[0] == "TIME" else {
            throw ParseError.badLine(line)
        }
        let timeStr = String(parts[1])
        var valid: Bool?
        var osf: Bool?
        for part in parts.dropFirst(2) {
            if let eq = part.firstIndex(of: "=") {
                let key = part[..<eq]
                let val = part[part.index(after: eq)...]
                if key == "valid" {
                    valid = val == "1"
                } else if key == "osf" {
                    osf = val == "1"
                }
            }
        }
        guard let valid, let osf else {
            throw ParseError.badLine(line)
        }
        let date = PanelClock.parse(text: timeStr)
        return TimeReply(timeString: timeStr, date: date, valid: valid, osf: osf)
    }

    public static func parse(line: String) throws -> TimeReply {
        try parse(line)
    }

    public static func parse(lines: [String]) throws -> TimeReply {
        guard let line = lines.first(where: { $0.hasPrefix("TIME ") || $0 == "TIME" }) else {
            throw ParseError.missingLine("TIME")
        }
        return try parse(line)
    }
}

/// One `HISTORY` row. A missing value is `nil`.
public struct HistoryRow: Hashable {
    public let sensor: Int
    public let ageHours: Int
    public let temperatureC: Double?
    public let humidityPct: Double?
    public let noiseDb: Double?
}

public enum HistoryReply {
    public static let header = "sensor,age_h,temp_c,rh_pct,noise_db"

    /// `lines` hold `BEGIN HISTORY`, the header and the rows.
    public static func parse(lines: [String]) throws -> [HistoryRow] {
        guard lines.first == "BEGIN HISTORY" else { throw ParseError.missingLine("BEGIN HISTORY") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        return try lines.dropFirst(2).map { line in
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == 5, let s = Int(c[0]), let a = Int(c[1]),
                  (0...10).contains(s), (0...23).contains(a) else { throw ParseError.badLine(line) }
            return HistoryRow(sensor: s, ageHours: a, temperatureC: number(c[2]), humidityPct: number(c[3]), noiseDb: number(c[4]))
        }
    }
}

/// One `WEEK` row: the daily minimum and maximum of one sensor. Day 0 is the day before the stamp.
/// `date` is empty without a stamp. A gap day has `nil` values.
public struct WeekRow: Hashable {
    public let sensor: Int
    public let day: Int
    public let date: String
    public let temperatureMinC: Double?
    public let temperatureMaxC: Double?
    public let humidityMinPct: Double?
    public let humidityMaxPct: Double?
    /// Hours above `mold_alert_limit_rh` (0 to 24). `nil` for a gap day, an empty field and a reply with 7 columns.
    public var moldHours: Int? = nil
    /// Hours at or below `dry_alert_limit_rh` (0 to 24). `nil` for a gap day, an empty field and a reply with 7 or 8 columns.
    public var dryHours: Int? = nil
    /// Hours at or above `heat_alert_limit_c` (0 to 24). `nil` for a gap day, an empty field and a reply with 7 to 9 columns.
    public var heatHours: Int? = nil
}

/// An empty date (no stamp) or `YYYY-MM-DD`.
private func isWeekDate(_ s: String) -> Bool {
    if s.isEmpty { return true }
    let u = Array(s.utf8)
    guard u.count == 10, u[4] == 0x2D, u[7] == 0x2D else { return false }
    return u.enumerated().allSatisfy { i, b in i == 4 || i == 7 || (0x30...0x39).contains(b) }
}

public enum WeekReply {
    public static let header = "sensor,day,date,temp_min_c,temp_max_c,rh_min_pct,rh_max_pct,mold_h,dry_h"
    /// Header of a firmware with the `heat_h` column (10 columns).
    public static let heatHeader = header + ",heat_h"
    /// Header of a firmware without the `dry_h` column.
    public static let moldHeader = "sensor,day,date,temp_min_c,temp_max_c,rh_min_pct,rh_max_pct,mold_h"
    /// Header of a firmware without the `mold_h` column.
    public static let legacyHeader = "sensor,day,date,temp_min_c,temp_max_c,rh_min_pct,rh_max_pct"

    /// `lines` hold `BEGIN WEEK`, the header and the rows. The header `heat_h` gives 10 columns, `dry_h` 9, `mold_h` 8, the old header 7.
    public static func parse(lines: [String]) throws -> [WeekRow] {
        guard lines.first == "BEGIN WEEK" else { throw ParseError.missingLine("BEGIN WEEK") }
        guard lines.count >= 2, lines[1] == heatHeader || lines[1] == header || lines[1] == moldHeader || lines[1] == legacyHeader else { throw ParseError.missingLine(header) }
        var seen = Set<Int>()
        return try lines.dropFirst(2).map { line in
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == (lines[1] == heatHeader ? 10 : lines[1] == header ? 9 : lines[1] == moldHeader ? 8 : 7), let s = Int(c[0]), let d = Int(c[1]),
                  (0...10).contains(s), (0...6).contains(d), isWeekDate(c[2]),
                  seen.insert(s * 7 + d).inserted else { throw ParseError.badLine(line) }
            func hours(_ index: Int) throws -> Int? {
                guard c.count > index, !c[index].isEmpty else { return nil }
                guard c[index].utf8.allSatisfy({ (0x30...0x39).contains($0) }), let h = Int(c[index]), (0...24).contains(h) else { throw ParseError.badLine(line) }
                return h
            }
            let row = WeekRow(sensor: s, day: d, date: c[2], temperatureMinC: number(c[3]), temperatureMaxC: number(c[4]),
                              humidityMinPct: number(c[5]), humidityMaxPct: number(c[6]), moldHours: try hours(7), dryHours: try hours(8), heatHours: try hours(9))
            // The firmware sends each value pair or none; a minimum above the maximum is a bad row.
            if let lo = row.temperatureMinC, let hi = row.temperatureMaxC, lo > hi { throw ParseError.badLine(line) }
            if let lo = row.humidityMinPct, let hi = row.humidityMaxPct, lo > hi { throw ParseError.badLine(line) }
            return row
        }
    }

    /// Sum of the dry hours of `sensor` over the days with a value. `nil` without such a day,
    /// also for a reply with 7 or 8 columns.
    public static func drySum(rows: [WeekRow], sensor: Int) -> Int? {
        let values = rows.filter { $0.sensor == sensor }.compactMap(\.dryHours)
        return values.isEmpty ? nil : values.reduce(0, +)
    }

    /// `HEAT <N> h` with the sum of the heat hours of `sensor` over the days with a value (0 to 168).
    /// `nil` without such a day, also for a reply with fewer than 10 columns.
    public static func heatLabel(rows: [WeekRow], sensor: Int) -> String? {
        let values = rows.filter { $0.sensor == sensor }.compactMap(\.heatHours)
        return values.isEmpty ? nil : "HEAT \(values.reduce(0, +)) h"
    }
}

/// One `TODAY` row: the range of one sensor since local midnight. An empty field gives `nil`.
public struct TodayRow: Hashable {
    public let sensor: Int
    public let name: String
    /// Hourly samples since midnight (0 to 24). 0 means no data.
    public let hours: Int
    public let temperatureMinC: Double?
    public let temperatureMaxC: Double?
    public let temperatureMeanC: Double?
    public let humidityMinPct: Double?
    public let humidityMaxPct: Double?
    public let humidityMeanPct: Double?
    /// Hours of the day above the mold limit; `nil` for an empty field and for the old header.
    public let moldHours: Int?
    /// Hours of the day at or below the dry limit; `nil` for an empty field and for the old header.
    public let dryHours: Int?
    /// Hours of the day at or above the heat limit; `nil` for an empty field and for a header without `heat_h`.
    public let heatHours: Int?

    public init(sensor: Int, name: String, hours: Int, temperatureMinC: Double?, temperatureMaxC: Double?,
                temperatureMeanC: Double?, humidityMinPct: Double?, humidityMaxPct: Double?, humidityMeanPct: Double?,
                moldHours: Int? = nil, dryHours: Int? = nil, heatHours: Int? = nil) {
        self.sensor = sensor; self.name = name; self.hours = hours
        self.temperatureMinC = temperatureMinC; self.temperatureMaxC = temperatureMaxC; self.temperatureMeanC = temperatureMeanC
        self.humidityMinPct = humidityMinPct; self.humidityMaxPct = humidityMaxPct; self.humidityMeanPct = humidityMeanPct
        self.moldHours = moldHours; self.dryHours = dryHours; self.heatHours = heatHours
    }
}

public enum TodayReply {
    /// Old header (9 columns).
    public static let header = "sensor,name,hours,temp_min_c,temp_max_c,temp_mean_c,rh_min_pct,rh_max_pct,rh_mean_pct"
    /// New header (11 columns) with the mold and dry hours.
    public static let headerWithHours = header + ",mold_h,dry_h"
    /// Newest header (12 columns) with the heat hours.
    public static let headerWithHeat = headerWithHours + ",heat_h"

    /// `lines` hold `BEGIN TODAY`, the header and the rows (without the `CRC32` line).
    public static func parse(lines: [String]) throws -> [TodayRow] {
        guard lines.first == "BEGIN TODAY" else { throw ParseError.missingLine("BEGIN TODAY") }
        guard lines.count >= 2, lines[1] == header || lines[1] == headerWithHours || lines[1] == headerWithHeat else { throw ParseError.missingLine(header) }
        let columns = lines[1] == headerWithHeat ? 12 : lines[1] == headerWithHours ? 11 : 9
        var seen = Set<Int>()
        return try lines.dropFirst(2).map { line in
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == columns, let s = plainInt(c[0]), (0...10).contains(s), let h = plainInt(c[2]), (0...24).contains(h),
                  seen.insert(s).inserted else { throw ParseError.badLine(line) }
            let values = try c[3...8].map { field -> Double? in
                if field.isEmpty { return nil }
                guard let d = plainDecimal(field) else { throw ParseError.badLine(line) }
                return d
            }
            var counts: [Int?] = [nil, nil, nil]
            if columns >= 11 {
                let parsed = try c[9...].map { field -> Int? in
                    if field.isEmpty { return nil }
                    guard let n = plainInt(field), (0...24).contains(n), n <= h else { throw ParseError.badLine(line) }
                    return n
                }
                counts.replaceSubrange(0..<parsed.count, with: parsed)
            }
            return TodayRow(sensor: s, name: c[1], hours: h,
                            temperatureMinC: values[0], temperatureMaxC: values[1], temperatureMeanC: values[2],
                            humidityMinPct: values[3], humidityMaxPct: values[4], humidityMeanPct: values[5],
                            moldHours: counts[0], dryHours: counts[1], heatHours: counts[2])
        }
    }

    /// The command to send again after an `ERR` reply to `cmd`: plain `TODAY` after `ERR BAD_ARG` for `TODAY N`
    /// (a firmware without the argument), else `nil`. The caller then keeps only the selected row (`keepOnly`).
    public static func retryAfterError(_ cmd: ConsoleCommand, text: String) -> ConsoleCommand? {
        guard case .todaySensor = cmd, text == "ERR BAD_ARG" else { return nil }
        return .today
    }

    /// The rows of `sensor` only; `nil` keeps all rows.
    public static func keepOnly(_ rows: [TodayRow], sensor: Int?) -> [TodayRow] {
        guard let sensor else { return rows }
        return rows.filter { $0.sensor == sensor }
    }

    /// Clear text for the error replies of `TODAY`; other text stays as it is.
    public static func message(_ reply: String) -> String {
        switch reply {
        case "ERR NO_TIME": return "Panel clock not set"
        case "ERR BAD_ARG": return "The panel rejected the command"
        default: return reply
        }
    }
}

/// One `EVENTS` row. `time` is empty when the RTC time was invalid.
public struct EventRow: Equatable {
    public let time: String
    public let event: String
    public let detail: Int
}

public enum EventsReply {
    public static let header = "time,event,detail"

    public static func parse(lines: [String]) throws -> [EventRow] {
        guard lines.first == "BEGIN EVENTS" else { throw ParseError.missingLine("BEGIN EVENTS") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        return try lines.dropFirst(2).map { line in
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == 3, let d = Int(c[2]) else { throw ParseError.badLine(line) }
            return EventRow(time: c[0], event: c[1], detail: d)
        }
    }
}

/// Digits with an optional leading minus; no plus sign, no space.
func plainInt(_ s: String) -> Int? {
    let digits = s.hasPrefix("-") ? s.dropFirst() : Substring(s)
    guard !digits.isEmpty, digits.allSatisfy({ $0.isASCII && $0.isNumber }) else { return nil }
    return Int(s)
}

/// `12`, `-3`, `21.5`: digits, one optional fraction and an optional leading minus.
private func plainDecimal(_ s: String) -> Double? {
    let body = s.hasPrefix("-") ? s.dropFirst() : Substring(s)
    let parts = body.split(separator: ".", omittingEmptySubsequences: false)
    guard (1...2).contains(parts.count),
          parts.allSatisfy({ !$0.isEmpty && $0.allSatisfy { $0.isASCII && $0.isNumber } }) else { return nil }
    return Double(s)
}

/// One `SCAN` row: one sensor in range.
public struct ScanRow: Equatable, Identifiable {
    public var id: String { mac }
    public let mac: String
    public let format: String
    public let rssi: Int
    /// Registry slot 1 to 5 that holds the sensor, `nil` for `-`.
    public let slot: Int?
    public let temperatureC: Double?
    public let humidityPct: Double?
    public let batteryPct: Double?
}

/// Parsed `SCAN` reply.
public struct ScanReply: Equatable {
    public static let header = "mac,format,rssi,slot,temp_c,rh_pct,battery_pct"
    public static let formats: Set<String> = ["WOIO", "METER", "BTHOME", "ATC", "THERMOPRO"]

    /// Rows in the order of the reply.
    public let rows: [ScanRow]
    /// MACs that the firmware dropped (`DROPPED,<N>` row), 0 without that row.
    public let dropped: Int
    /// Rows with the strongest signal first; equal RSSI keeps the order of the reply.
    public var sortedByRssi: [ScanRow] {
        rows.enumerated().sorted { $0.element.rssi != $1.element.rssi ? $0.element.rssi > $1.element.rssi : $0.offset < $1.offset }.map(\.element)
    }

    /// `lines` hold `BEGIN SCAN`, the header and the rows.
    public static func parse(lines: [String]) throws -> ScanReply {
        guard lines.first == "BEGIN SCAN" else { throw ParseError.missingLine("BEGIN SCAN") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        var rows: [ScanRow] = []
        var dropped = 0
        var seenDropped = false
        var seen = Set<String>()
        for line in lines.dropFirst(2) {
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            if c.first == "DROPPED" {
                guard line == lines.last else { throw ParseError.badLine(line) } // the firmware sends it last
                guard c.count == 2, let n = plainInt(c[1]), n >= 0, !seenDropped else { throw ParseError.badLine(line) }
                seenDropped = true
                dropped = n
                continue
            }
            guard c.count == 7, SlotAssignment.isValidMac(c[0]), formats.contains(c[1]), let rssi = plainInt(c[2]),
                  (-127...0).contains(rssi) else {
                throw ParseError.badLine(line)
            }
            guard seen.insert(c[0].uppercased()).inserted else { throw ParseError.badLine(line) } // one row per MAC
            var slot: Int?
            if c[3] != "-" {
                guard let n = plainInt(c[3]), SlotAssignment.slots.contains(n) else { throw ParseError.badLine(line) }
                slot = n
            }
            // A value is a plain number or empty/`--`; "nan" and "inf" are not.
            let ranges: [ClosedRange<Double>] = [-50...100, 0...100, 0...100] // C, %RH, % as the firmware accepts them
            let values = try zip(c[4...6], ranges).map { text, range -> Double? in
                if text.isEmpty || text == "--" { return nil }
                // Plain decimal text only: no hex float, nan, inf, "5.", ".5" or "1--2".
                guard let v = plainDecimal(text), range.contains(v) else {
                    throw ParseError.badLine(line)
                }
                return v
            }
            rows.append(ScanRow(
                mac: c[0].uppercased(), format: c[1], rssi: rssi, slot: slot,
                temperatureC: values[0], humidityPct: values[1], batteryPct: values[2]))
        }
        return ScanReply(rows: rows, dropped: dropped)
    }
}

/// Parsed `CONFIG` reply.
public struct ConfigReply: Equatable {
    public let values: [String: String]
    /// Keys in the order of the reply.
    public let keys: [String]
    /// `SD` or `DEFAULT`.
    public let source: String?
    public let rejectedLines: [Int]
    /// Reason of each rejected line, same order as `rejectedLines`: `UNKNOWN_KEY`, `BAD_VALUE`, `DUPLICATE_MAC`
    /// or another text of a newer firmware; `nil` for an old firmware line `REJECTED line=<N>` without a reason.
    public let rejectedReasons: [String?]
    /// `WARN key=<key> reason=<REASON>` lines of the firmware, in reply order. Empty for an old firmware.
    public let warnings: [ConfigWarning]

    /// `calib_max_age_d`: calibration age limit in days, 0 is off. A missing key (older firmware) or a value that is not
    /// 0 or a plain number from 90 to 730 keeps `CalibrationAgeRow.warnAboveDays`.
    public var calibMaxAgeDays: Int {
        guard let text = values["calib_max_age_d"]?.trimmingCharacters(in: .whitespaces), let n = Int(text), n == 0 || (90...730).contains(n)
        else { return CalibrationAgeRow.warnAboveDays }
        return n
    }

    /// Quiet hours window from `quiet_hours_start_hour` and `quiet_hours_end_hour` (defaults 22..7).
    public var quietHours: QuietHoursWindow {
        let start = values["quiet_hours_start_hour"]
            .flatMap { Int($0.trimmingCharacters(in: .whitespaces)) }
            .flatMap { (0...23).contains($0) ? $0 : nil }
            ?? QuietHoursWindow.defaultStartHour
        let end = values["quiet_hours_end_hour"]
            .flatMap { Int($0.trimmingCharacters(in: .whitespaces)) }
            .flatMap { (0...23).contains($0) ? $0 : nil }
            ?? QuietHoursWindow.defaultEndHour
        return QuietHoursWindow(startHour: start, endHour: end)
    }

    public init(values: [String: String], keys: [String] = [], source: String? = nil, rejectedLines: [Int] = [],
                rejectedReasons: [String?]? = nil, warnings: [ConfigWarning] = []) {
        self.warnings = warnings
        self.values = values
        self.keys = keys.isEmpty ? Array(values.keys) : keys
        self.source = source
        self.rejectedLines = rejectedLines
        self.rejectedReasons = rejectedReasons ?? Array(repeating: nil, count: rejectedLines.count)
    }

    public static func parse(lines: [String]) throws -> ConfigReply {
        var values: [String: String] = [:]
        var keys: [String] = []
        var source: String?
        var rejected: [Int] = []
        var reasons: [String?] = []
        var warnings: [ConfigWarning] = []
        for line in lines {
            if line.hasPrefix("SOURCE ") {
                source = String(line.dropFirst(7))
            } else if line.hasPrefix("REJECTED line=") {
                // "REJECTED line=<N>" (old firmware) or "REJECTED line=<N> reason=<TEXT>"; a line without a number
                // and extra fields of a newer firmware are tolerated, as in the Kotlin parsers.
                let parts = line.dropFirst(14).split(separator: " ", omittingEmptySubsequences: true)
                if let first = parts.first, let n = Int(first) {
                    rejected.append(n)
                    if parts.count > 1, parts[1].hasPrefix("reason="), parts[1].count > 7 {
                        reasons.append(String(parts[1].dropFirst(7)))
                    } else {
                        reasons.append(nil)
                    }
                }
            } else if line.hasPrefix("WARN ") {
                // "WARN key=<key> reason=<REASON>": no setting. A line without both fields is dropped.
                var key: String?, reason: String?
                for part in line.dropFirst(5).split(separator: " ", omittingEmptySubsequences: true) {
                    if part.hasPrefix("key=") { key = String(part.dropFirst(4)) }
                    if part.hasPrefix("reason=") { reason = String(part.dropFirst(7)) }
                }
                if let key, let reason, !key.isEmpty, !reason.isEmpty { warnings.append(ConfigWarning(key: key, reason: reason)) }
            } else if let eq = line.firstIndex(of: "=") {
                let k = String(line[..<eq])
                if values[k] == nil { keys.append(k) }
                values[k] = String(line[line.index(after: eq)...])
            } else {
                throw ParseError.badLine(line)
            }
        }
        guard !values.isEmpty else { throw ParseError.missingLine("key=value") }
        return ConfigReply(values: values, keys: keys, source: source, rejectedLines: rejected, rejectedReasons: reasons,
                           warnings: warnings)
    }

    /// Unit of the `STATUS` temperatures (`temp_unit`): `C` or `F`; `nil` when the reply has no valid key.
    /// `HISTORY`, the telemetry frame and the card files stay in Celsius.
    public var temperatureUnit: String? {
        values["temp_unit"].flatMap { $0 == "C" || $0 == "F" ? $0 : nil }
    }

    /// `ble_console` value; 0 when the firmware does not report the key.
    public var bleConsoleLevel: Int { Int(values["ble_console"] ?? "") ?? 0 }

    /// Sensor name for tile index (0 = onboard_name). A slot tile (1..10) shows the name that is bound to
    /// `activeMac`, the MAC of the sensor in the slot; the telemetry frame carries no MAC, so the default is
    /// the fixed MAC of the slot (`slotN_mac`). A slot without a known MAC has no name: `slotN_name` never
    /// shows for another sensor.
    public func name(forSlot slot: Int, activeMac: String? = nil) -> String? {
        if slot == 0 {
            if let n = values["onboard_name"], !n.isEmpty { return n }
            return nil
        }
        guard (1...10).contains(slot) else { return nil }
        return name(forMac: activeMac ?? mac(forSlot: slot))
    }

    /// Name of the sensor with `mac`: the `slotN_name` of the slot whose fixed MAC (`slotN_mac`) equals
    /// `mac`, whatever slot the sensor sits in. `nil` for an unknown or zero MAC and for a fixed MAC without a name.
    public func name(forMac mac: String?) -> String? {
        guard let wanted = Self.normalizedMac(mac) else { return nil }
        for slot in 1...10 where Self.normalizedMac(values["slot\(slot)_mac"]) == wanted {
            if let n = values["slot\(slot)_name"], !n.isEmpty { return n }
            return nil
        }
        return nil
    }

    /// Upper-case hex pairs separated by colons; `nil` for a malformed or all-zero MAC.
    static func normalizedMac(_ mac: String?) -> String? {
        guard let mac else { return nil }
        let hex = mac.filter { $0 != ":" && $0 != "-" }.uppercased()
        guard hex.count == 12, hex.allSatisfy({ $0.isHexDigit }), hex.contains(where: { $0 != "0" }) else { return nil }
        var out: [String] = []
        var i = hex.startIndex
        while i < hex.endIndex {
            let j = hex.index(i, offsetBy: 2)
            out.append(String(hex[i..<j]))
            i = j
        }
        return out.joined(separator: ":")
    }

    /// True when the config names or fixes the slot (`slotN_name` or `slotN_mac`): the firmware keeps a tile for it
    /// even without a reading, although a name alone shows only the default title.
    public func isConfigured(slot: Int) -> Bool {
        guard (1...10).contains(slot) else { return slot == 0 }
        return !(values["slot\(slot)_name"] ?? "").isEmpty || mac(forSlot: slot) != nil
    }

    /// Fixed MAC for slot index (1..10 = slot1_mac..slot10_mac).
    public func mac(forSlot slot: Int) -> String? {
        guard (1...10).contains(slot) else { return nil }
        if let m = values["slot\(slot)_mac"], !m.isEmpty { return m }
        return nil
    }
}

/// The console commands that the app may send. The app sends one only after a user action.
public enum ConsoleCommand: Equatable {
    case status, history, events, week, config, version, scan, screen
    /// `HISTORY N` (N 0 to 10): the 24-hour history of one sensor.
    case historySensor(Int)
    /// `HISTORY N H` (N 0 to 10, H 1 to 24): only the newest H rows of one sensor (firmware with the hour window).
    case historySensorHours(Int, Int)
    /// `EVENTS N` (N 1 to 16): the newest N rows of the event ring, oldest first (USB and BLE).
    case eventsNewest(Int)
    /// `REJECTS`: the packets that the last BLE scan rejected (works on USB and on BLE).
    case rejects
    /// `ALERTS`: the tiles behind each active alert (RTC copy only; USB and BLE at each `ble_console` level).
    case alerts
    /// `RECEPTION`: the scan mask of each occupied registry slot (RTC copy only; USB and BLE at each `ble_console` level).
    case reception
    /// `CONFIG CHANGED`: the keys that differ from the default (USB and BLE at each `ble_console` level).
    case configChanged
    /// `SELFTEST`: runs each onboard hardware check once (USB and BLE; the BLE scan check skips on BLE).
    case selfTest
    case list
    case dump(String)
    /// `VERIFY <name>`: checks the rows of one log file on the card (USB only).
    case verify(String)
    case time
    case timeSet(Date)
    case beep(Int)
    case pattern(Int)
    case mute(Bool)
    /// `SNOOZE M` (M 0 to 720 minutes): mutes the chime for a time; 0 ends a running snooze. The firmware answers `ERR READ_ONLY` on BLE with `ble_console` 1.
    case snooze(Int)
    /// `ACK N` (N 0 to 7): stops the chime reminder of one active alert. The firmware answers `ERR NOT_ACTIVE` for an alert that is off.
    case ack(Int)
    /// `ACK ALL`: stops the chime reminder of each active alert at once. The firmware answers `OK ACK ALL <2 hex digits>` or `ERR NOT_ACTIVE`.
    case ackAll
    case rtcTrim
    /// `NTP SYNC`: one Wi-Fi clock sync (USB serial only). The firmware blocks for about 14 s and answers `OK NTP SYNC`, `ERR NO_WIFI`, `ERR NTP_FAILED <reason>` or `ERR NOT_OVER_BLE`.
    case ntpSync
    /// `IDENTIFY`: shows the identify screen on the panel. The firmware answers `OK IDENTIFY <4 hex digits>` (USB and BLE).
    case identify
    /// `SLOT CLEAR N` (N 1 to 10): frees one registry slot at once. The firmware answers `ERR FIXED_MAC` for a slot with a fixed MAC.
    case slotClear(Int)
    /// `SLOT SWAP A B` (A and B 1 to 10, different): swaps the registry data of two slots. The firmware answers `ERR FIXED_MAC` or `ERR SLOT_OFF` and changes nothing.
    case slotSwap(Int, Int)
    /// `SLOT REPLACE N MAC` (N 1 to 10, MAC `AA:BB:CC:DD:EE:FF` and not all zero): binds a new sensor to the slot and keeps the room data. The firmware sets the offsets and the gain of the slot back to the default.
    case slotReplace(Int, String)
    /// `SLOT ADOPT N` (N 1 to 10): binds the strongest rejected sensor near the panel to the slot. The firmware answers `OK SLOT ADOPT <N> <MAC> <RSSI>`, `ERR NO_CANDIDATE` or `ERR AMBIGUOUS`.
    case slotAdopt(Int)
    case set(key: String, value: String)
    /// `SET BEGIN`: starts the batch mode. The firmware answers `OK SET BEGIN`; an older firmware answers `ERR` and the app sends single `SET` lines.
    case setBegin
    /// `SET COMMIT`: writes the queued keys in one file write. The firmware answers `OK SET COMMIT <N>`.
    case setCommit
    /// `SET ABORT`: drops the queue. The firmware answers `OK SET ABORT`.
    case setAbort
    case calib(Int)
    /// `BATTERY CAL <mV>` (mV 2500 to 4400): the panel value, the measured value and the proposed `battery_offset_mv`. The firmware answers `ERR NO_BATTERY` without a cell and `ERR BAD_ARG` outside the range.
    case batteryCal(Int)
    case salt(Int)
    /// `SALT N MGCL2`: the same check against saturated magnesium chloride.
    case saltMagnesium(Int)
    /// `FRSI R W` (6 hours) or `FRSI R W <H>` (H 3 to 24; R 0 to 10 room sensor, W 1 to 10 wall slot, different): the
    /// temperature factor of a wall. An older firmware answers `ERR BAD_ARG` for `FRSI R W <H>`.
    case frsi(room: Int, wall: Int, hours: Int)
    /// `SPREAD` (6 hours) or `SPREAD <H>` (H 7 to 24): the co-location check of all sensors (RTC copy only).
    /// An older firmware answers `ERR BAD_ARG` for `SPREAD <H>`.
    case spread(hours: Int)
    /// `SPREAD QUICK`: one hour of five-minute means (USB power only). An older firmware answers `ERR BAD_ARG`.
    case spreadQuick
    /// `TAIL N` (N 1 to 72): the newest N hourly climate rows from the MicroSD card (USB and BLE).
    case tail(Int)
    /// `DAYS N` (N 1 to 31): the newest N daily summary rows from the MicroSD card (USB and BLE).
    case days(Int)
    /// `HELP`: the transport rules of each command word (no card access; USB and BLE at each `ble_console` level).
    case help
    /// `REBOOT`: restarts the panel (USB serial only). The firmware answers `OK REBOOT` and restarts; `ERR NOT_OVER_BLE` on BLE, `ERR BAD_ARG` for extra text.
    case reboot
    /// `CALIB AGE`: the date of the last offset or gain `SET` of each sensor (NVS and RTC clock, no card access; USB and BLE).
    case calibAge
    /// `CONFIG RESTORE`: swaps `config.bak` back to `config.ini` (undo of the last write; a second restore undoes the first). The firmware answers `OK CONFIG RESTORE`, `ERR NO_BACKUP`, `ERR NO_CARD`, `ERR TOO_LARGE`, `ERR WRITE_FAILED` or `ERR READ_ONLY` (BLE with `ble_console` 1).
    case configRestore
    /// `CONFIG BACKUP`: the keys that `CONFIG RESTORE` would change, with the current and the backup value (read only, USB and BLE at each `ble_console` level). An older firmware answers `ERR BAD_ARG` or an unknown-command error.
    case configBackup
    /// `CRASH`: the summary of the last core dump, or `CRASH NONE` (read only, USB and BLE at each `ble_console` level). An older firmware answers an unknown-command error.
    case crash
    /// `CRASH CLEAR`: erases the core dump. The firmware answers `OK CRASH CLEAR`, `ERR ERASE_FAILED` or `ERR READ_ONLY` (BLE with `ble_console` 1).
    case crashClear
    /// `TODAY`: minimum, maximum and mean of each sensor since local midnight (RTC copy only, USB and BLE).
    case today
    /// `TODAY N` (N 0 to 10): the row of one sensor only. An older firmware answers `ERR BAD_ARG`.
    case todaySensor(Int)

    /// Smallest and largest window of `SPREAD` in hours.
    public static let spreadMinHours = 6
    public static let spreadMaxHours = 24
    /// Windows of the picker in `CalibrationView`.
    public static let spreadWindows = [6, 12, 24]
    /// Smallest, default and largest window of `FRSI` in hours; the default sends plain `FRSI R W`.
    public static let frsiMinHours = 3
    public static let frsiDefaultHours = 6
    public static let frsiMaxHours = 24
    /// Windows of the picker in `CalibrationView`.
    public static let frsiWindows = [3, 6, 12, 24]
    /// Picker tag of the `Quick (1 h)` choice; the hour windows use their hour count.
    public static let spreadQuickTag = 0
    /// Samples that `SPREAD QUICK` needs (12 five-minute means).
    public static let spreadQuickSamples = 12
    /// Text for the disabled Quick choice on battery power.
    public static let spreadQuickPowerText = "Needs USB power"

    /// The command of a picker tag: `SPREAD QUICK` for the Quick tag, else `SPREAD <H>`.
    public static func spreadCommand(tag: Int) -> ConsoleCommand {
        tag == spreadQuickTag ? .spreadQuick : .spread(hours: tag)
    }

    /// `Needs USB power` when the `POWER` line of `STATUS` gives `src=BAT`, else `nil` (unknown power does not block).
    public static func spreadQuickBlockText(powerSource: String?) -> String? {
        powerSource == "BAT" ? spreadQuickPowerText : nil
    }

    /// Message for a failed `SPREAD QUICK`: an older firmware answers `ERR BAD_ARG`.
    public static func spreadQuickErrorMessage(text: String) -> String? {
        text == "ERR BAD_ARG" ? spreadFirmwareText : nil
    }

    /// Text for `ERR BAD_ARG` of `SPREAD <H>` from a firmware without the hour argument.
    public static let spreadFirmwareText = "Firmware update needed"

    /// Message for a failed `SPREAD`: `Firmware update needed` for `ERR BAD_ARG` of `SPREAD <H>`, else `nil`.
    /// The 6 hour window sends plain `SPREAD`, so its `ERR BAD_ARG` is no sign of an old firmware.
    public static func spreadErrorMessage(hours: Int, text: String) -> String? {
        guard text == "ERR BAD_ARG", hours != spreadMinHours else { return nil }
        return spreadFirmwareText
    }

    public static func beep(bit: Int) -> ConsoleCommand { .beep(bit) }
    public static func pattern(n: Int) -> ConsoleCommand { .pattern(n) }

    /// Text for the replies of `ACK` and `ACK ALL`; other text stays as it is.
    public static func ackMessage(_ reply: String) -> String {
        if reply.hasPrefix("OK ACK ALL ") {
            let hex = String(reply.dropFirst("OK ACK ALL ".count))
            if hex.utf8.count == 2,
               hex.utf8.allSatisfy({ ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) || ($0 >= 0x41 && $0 <= 0x46) }),
               let mask = UInt8(hex, radix: 16), mask != 0 {
                let names = (0..<8).compactMap { bit -> String? in
                    guard mask & (1 << UInt8(bit)) != 0 else { return nil }
                    return ackAlertName(bit)
                }
                if !names.isEmpty {
                    return "Acknowledged: " + names.joined(separator: ", ")
                }
            }
        }
        switch reply {
        case "ERR NOT_ACTIVE": return "The alert is off"
        case "ERR READ_ONLY": return "Set ble_console=2 to apply"
        default: return reply
        }
    }

    /// Text for the replies of `IDENTIFY`; other text stays as it is.
    public static func identifyMessage(_ reply: String) -> String {
        if let identify = try? IdentifyReply.parse(reply) { return "Panel shows RLCD \(identify.code)" }
        switch reply {
        case "ERR BAD_ARG": return "The panel rejected the command"
        default: return reply
        }
    }

    /// Text for the replies of `SLOT SWAP`; other text stays as it is.
    public static func slotSwapMessage(_ reply: String) -> String {
        switch reply {
        case "ERR FIXED_MAC": return "A slot with a fixed MAC cannot be swapped"
        case "ERR SLOT_OFF": return "A disabled slot cannot be swapped"
        case "ERR READ_ONLY": return "Set ble_console=2 to apply"
        default: return reply
        }
    }

    /// Text for the replies of `SLOT REPLACE`; other text stays as it is.
    public static func slotReplaceMessage(_ reply: String) -> String {
        if reply.hasPrefix("OK SLOT REPLACE") { return "Sensor replaced" }
        switch reply {
        case "ERR DUPLICATE_MAC": return "Another slot already holds this MAC"
        case "ERR NO_CARD": return "The panel found no MicroSD card"
        case "ERR WRITE_FAILED": return "The panel could not write config.ini"
        case "ERR TOO_LARGE": return "config.ini would be too large"
        case "ERR BAD_ARG": return "The panel rejected the slot or the MAC"
        case "ERR READ_ONLY": return "Set ble_console=2 to apply"
        default: return reply
        }
    }

    /// Text for the replies of `SLOT ADOPT`; other text stays as it is. An `OK` line shows the MAC and the RSSI.
    public static func slotAdoptMessage(_ reply: String) -> String {
        if let ok = SlotAdoptReply.parse(reply) { return ok.text }
        switch reply {
        case "ERR NO_CANDIDATE": return SlotAdopt.noCandidateText
        case "ERR AMBIGUOUS": return SlotAdopt.ambiguousText
        case "ERR DUPLICATE_MAC": return "Another slot already holds this MAC"
        case "ERR NO_CARD": return "The panel found no MicroSD card"
        case "ERR WRITE_FAILED": return "The panel could not write config.ini"
        case "ERR TOO_LARGE": return "config.ini would be too large"
        case "ERR BAD_ARG": return "The panel rejected the slot"
        case "ERR READ_ONLY": return "Set ble_console=2 to apply"
        default: return reply
        }
    }

    /// Text for the replies of `CONFIG RESTORE`; other text stays as it is.
    public static func configRestoreMessage(_ reply: String) -> String {
        switch reply {
        case "OK CONFIG RESTORE": return "Last change undone"
        case "ERR NO_BACKUP": return "No backup to restore"
        case "ERR NO_CARD": return "The panel found no MicroSD card"
        case "ERR WRITE_FAILED": return "The panel could not write config.ini"
        case "ERR TOO_LARGE": return "config.ini would be too large"
        case "ERR READ_ONLY": return "Set ble_console=2 to apply"
        default: return reply
        }
    }

    /// Text for the replies of `REBOOT`; unknown text stays as it is.
    public static func rebootMessage(_ reply: String) -> String {
        switch reply {
        case "OK REBOOT": return "Panel restarting"
        case "ERR NOT_OVER_BLE": return "Restart needs the USB serial link"
        case "ERR BAD_ARG": return "The panel rejected the command"
        default: return reply
        }
    }

    /// Text for the replies of `NTP SYNC`; unknown text and an unknown reason stay as they are.
    public static func ntpSyncMessage(_ reply: String) -> String {
        let failed = "ERR NTP_FAILED "
        if reply.hasPrefix(failed) {
            switch String(reply.dropFirst(failed.count)) {
            case "WIFI_FAILED": return "Clock sync failed: Wi-Fi did not connect"
            case "NTP_TIMEOUT": return "Clock sync failed: the time server did not answer"
            case "RTC_WRITE_FAILED": return "Clock sync failed: the clock chip did not accept the time"
            default: return reply
            }
        }
        switch reply {
        case "OK NTP SYNC": return "Clock synced"
        case "ERR NO_WIFI": return "No Wi-Fi credentials on the panel"
        case "ERR NOT_OVER_BLE": return "Clock sync needs the USB serial link"
        default: return reply
        }
    }

    /// True when two or more repeatable active alert bits (all bits except `CHARGE_FULL`, bit 4) are not acknowledged yet.
    public static func canAcknowledgeAll(alertMask: UInt8, ackedMask: UInt8) -> Bool {
        let open = alertMask & ~ackedMask & ~AlertMask.chargeFull.rawValue
        return open.nonzeroBitCount >= 2
    }

    private static func ackAlertName(_ bit: Int) -> String? {
        switch bit {
        case 0: return "Freezer"
        case 1: return "Humidity"
        case 2: return "Noise high"
        case 3: return "Sensor lost"
        case 4: return "Charge full"
        case 5: return "Ventilate"
        case 6: return "Sensor battery"
        case 7: return "Heat"
        default: return nil
        }
    }

    /// Keys whose empty value the firmware accepts (no fixed MAC).
    static let emptyAllowedKeys: Set<String> = Set((1...10).map { "slot\($0)_mac" })

    /// Text without the line end. Returns `nil` for a key or value that the firmware cannot take
    /// (empty value except for `slotN_mac`, white space, `=` in the key, or a line above 40 bytes).
    public var line: String? {
        switch self {
        case .status: return "STATUS"
        case .history: return "HISTORY"
        case let .historySensor(n): return (0...10).contains(n) ? "HISTORY \(n)" : nil
        case let .historySensorHours(n, h): return (0...10).contains(n) && (1...24).contains(h) ? "HISTORY \(n) \(h)" : nil
        case .events: return "EVENTS"
        case let .eventsNewest(n): return (1...16).contains(n) ? "EVENTS \(n)" : nil
        case .week: return "WEEK"
        case let .spread(hours):
            guard (ConsoleCommand.spreadMinHours...ConsoleCommand.spreadMaxHours).contains(hours) else { return nil }
            return hours == ConsoleCommand.spreadMinHours ? "SPREAD" : "SPREAD \(hours)"
        case .spreadQuick: return "SPREAD QUICK"
        case .help: return "HELP"
        case .today: return "TODAY"
        case let .todaySensor(n): return (0...10).contains(n) ? "TODAY \(n)" : nil
        case let .tail(rows): return (1...72).contains(rows) ? "TAIL \(rows)" : nil
        case let .days(rows): return (1...31).contains(rows) ? "DAYS \(rows)" : nil
        case .config: return "CONFIG"
        case .configChanged: return "CONFIG CHANGED"
        case .version: return "VERSION"
        case .scan: return "SCAN"
        case .rejects: return "REJECTS"
        case .alerts: return "ALERTS"
        case .reception: return "RECEPTION"
        case .selfTest: return "SELFTEST"
        case .screen: return "SCREEN"
        case .list: return "LIST"
        case let .dump(name): return LogArchive.isValidName(name) ? "DUMP \(name)" : nil
        case let .verify(name): return LogArchive.isValidName(name) ? "VERIFY \(name)" : nil
        case .time: return "TIME"
        case let .timeSet(date):
            guard let formatted = PanelClock.format(date: date) else { return nil }
            return "TIME SET \(formatted)"
        case let .beep(bit):
            guard (0...7).contains(bit) else { return nil }
            return "BEEP \(bit)"
        case let .pattern(n):
            guard (0...2).contains(n) else { return nil }
            return "PATTERN \(n)"
        case let .mute(on): return on ? "MUTE 1" : "MUTE 0"
        case let .snooze(minutes):
            guard (0...720).contains(minutes) else { return nil }
            return "SNOOZE \(minutes)"
        case let .ack(bit):
            guard (0...7).contains(bit) else { return nil }
            return "ACK \(bit)"
        case .ackAll: return "ACK ALL"
        case .rtcTrim: return "RTC TRIM"
        case .ntpSync: return "NTP SYNC"
        case .reboot: return "REBOOT"
        case .calibAge: return "CALIB AGE"
        case .configRestore: return "CONFIG RESTORE"
        case .configBackup: return "CONFIG BACKUP"
        case .crash: return "CRASH"
        case .crashClear: return "CRASH CLEAR"
        case .identify: return "IDENTIFY"
        case let .slotClear(slot):
            guard SlotAssignment.slots.contains(slot) else { return nil }
            return "SLOT CLEAR \(slot)"
        case let .slotSwap(a, b):
            guard (1...10).contains(a), (1...10).contains(b), a != b else { return nil }
            return "SLOT SWAP \(a) \(b)"
        case let .slotReplace(slot, mac):
            guard SlotAssignment.slots.contains(slot), SlotAssignment.isValidMac(mac),
                  mac.contains(where: { $0 != "0" && $0 != ":" }) else { return nil }
            return "SLOT REPLACE \(slot) \(mac.uppercased())"
        case let .slotAdopt(slot):
            guard SlotAssignment.slots.contains(slot) else { return nil }
            return "SLOT ADOPT \(slot)"
        case let .calib(reference):
            guard (0...10).contains(reference) else { return nil }
            return "CALIB \(reference)"
        case let .batteryCal(millivolts):
            guard BatteryCalReply.millivoltRange.contains(millivolts) else { return nil }
            return "BATTERY CAL \(millivolts)"
        case let .salt(reference):
            guard (0...10).contains(reference) else { return nil }
            return "SALT \(reference)"
        case let .saltMagnesium(reference):
            guard (0...10).contains(reference) else { return nil }
            return "SALT \(reference) MGCL2"
        case let .frsi(room, wall, hours):
            guard (0...10).contains(room), (1...10).contains(wall), room != wall,
                  (ConsoleCommand.frsiMinHours...ConsoleCommand.frsiMaxHours).contains(hours) else { return nil }
            return hours == ConsoleCommand.frsiDefaultHours ? "FRSI \(room) \(wall)" : "FRSI \(room) \(wall) \(hours)"
        case .setBegin: return "SET BEGIN"
        case .setCommit: return "SET COMMIT"
        case .setAbort: return "SET ABORT"
        case let .set(key, value):
            let text = "SET \(key)=\(value)"
            let bad = CharacterSet.whitespacesAndNewlines.union(.controlCharacters)
            guard !key.isEmpty, !value.isEmpty || Self.emptyAllowedKeys.contains(key), !key.contains("="),
                  key.rangeOfCharacter(from: bad) == nil, value.rangeOfCharacter(from: bad) == nil,
                  text.utf8.count <= 40 else { return nil }
            return text
        }
    }

    public var data: Data? { line.map { Data(($0 + "\n").utf8) } }
}

/// BLE console bridge (Nordic UART service).
public enum ConsoleBridge {
    public static let serviceUUID = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E"
    public static let rxUUID = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E"
    public static let txUUID = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E"
}

/// Reply of `IDENTIFY`: `OK IDENTIFY <4 hex digits>` (the last 4 hex digits of the panel BLE MAC, shown on the panel as `RLCD <XXXX>`).
public struct IdentifyReply: Equatable {
    /// Four upper case hex digits.
    public let code: String

    public static func parse(_ line: String) throws -> IdentifyReply {
        let prefix = "OK IDENTIFY "
        guard line.hasPrefix(prefix) else { throw ParseError.badLine(line) }
        let hex = line.dropFirst(prefix.count)
        guard hex.utf8.count == 4,
              hex.utf8.allSatisfy({ ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x41 && $0 <= 0x46) || ($0 >= 0x61 && $0 <= 0x66) })
        else { throw ParseError.badLine(line) }
        return IdentifyReply(code: hex.uppercased())
    }
}
