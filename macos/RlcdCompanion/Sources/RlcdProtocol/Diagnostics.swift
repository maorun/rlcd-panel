import Foundation

private func fieldMap(_ line: String) -> [String: String] {
    var out: [String: String] = [:]
    for part in line.split(separator: " ").dropFirst() {
        if let eq = part.firstIndex(of: "=") {
            out[String(part[..<eq])] = String(part[part.index(after: eq)...])
        }
    }
    return out
}

/// A counter field: `--` gives `nil`; a missing key or a non-numeric text is a parse error.
private func counter(_ f: [String: String], _ key: String, line: String) throws -> Int? {
    guard let s = f[key] else { throw ParseError.badLine(line) }
    if s == "--" { return nil }
    guard !s.isEmpty, s.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }), let n = Int(s) else { throw ParseError.badLine(line) }
    return n
}

/// A signed counter field: an optional `-` and digits; `--` gives `nil`.
private func signedCounter(_ f: [String: String], _ key: String, line: String) throws -> Int? {
    guard let s = f[key] else { throw ParseError.badLine(line) }
    if s == "--" { return nil }
    let digits = s.hasPrefix("-") ? String(s.dropFirst()) : s
    guard !digits.isEmpty, digits.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }), let n = Int(s) else { throw ParseError.badLine(line) }
    return n
}

private func decimal(_ f: [String: String], _ key: String, line: String) throws -> Double? {
    guard let s = f[key] else { throw ParseError.badLine(line) }
    if s == "--" { return nil }
    // Plain decimal text only: digits with at most one point, as the firmware prints it.
    let parts = s.split(separator: ".", omittingEmptySubsequences: false)
    guard parts.count <= 2, parts.allSatisfy({ !$0.isEmpty && $0.utf8.allSatisfy { $0 >= 0x30 && $0 <= 0x39 } }),
          let d = Double(s) else { throw ParseError.badLine(line) }
    return d
}

/// `SHTC3 nack=<N> short=<N> crc=<N> run=<N> retried=<N>`: failed reads of the onboard sensor by cause.
/// `retried` counts the retries after a soft reset; old firmware has no such field and gives `nil`.
public struct Shtc3Stats: Equatable {
    /// The firmware inverts the diagnostics line from this run length on.
    public static let alertRun = 3
    public let nack: Int?
    public let short: Int?
    public let crc: Int?
    /// Failures in a row.
    public let run: Int?
    /// Retries after a soft reset, also those that succeeded; `nil` for old firmware.
    public var retried: Int? = nil

    public var isAlert: Bool { (run ?? 0) >= Self.alertRun }

    public static func parse(line: String) throws -> Shtc3Stats {
        let f = fieldMap(line)
        return Shtc3Stats(
            nack: try counter(f, "nack", line: line), short: try counter(f, "short", line: line),
            crc: try counter(f, "crc", line: line), run: try counter(f, "run", line: line),
            retried: f["retried"] == nil ? nil : try counter(f, "retried", line: line))
    }
}

/// `BLE rejected=<N> last=<MAC|--> woio=<N> meter=<N> bthome=<N> atc=<N>[ thermopro=<N>][ unassigned=<N>][ jumps=<N>]`.
public struct BleRejectMetrics: Equatable {
    public let rejected: Int?
    public let lastMac: String?
    public let woio: Int?
    public let meter: Int?
    public let bthome: Int?
    public let atc: Int?
    public let thermopro: Int?
    /// Packets of a new MAC that `slot_auto_assign=0` blocked. `nil` for an older firmware.
    public let unassigned: Int?
    /// Pending packets of a large reading jump that `JumpGuard` dropped. `nil` for an older firmware.
    public let jumps: Int?

    public init(
        rejected: Int? = nil, lastMac: String? = nil, woio: Int? = nil, meter: Int? = nil,
        bthome: Int? = nil, atc: Int? = nil, thermopro: Int? = nil, unassigned: Int? = nil, jumps: Int? = nil
    ) {
        self.rejected = rejected
        self.lastMac = lastMac
        self.woio = woio
        self.meter = meter
        self.bthome = bthome
        self.atc = atc
        self.thermopro = thermopro
        self.unassigned = unassigned
        self.jumps = jumps
    }

    public static func parse(line: String) throws -> BleRejectMetrics {
        let f = fieldMap(line)
        guard let last = f["last"] else { throw ParseError.badLine(line) }
        return BleRejectMetrics(
            rejected: try counter(f, "rejected", line: line), lastMac: last == "--" ? nil : last,
            woio: try counter(f, "woio", line: line), meter: try counter(f, "meter", line: line),
            bthome: try counter(f, "bthome", line: line), atc: try counter(f, "atc", line: line),
            thermopro: f["thermopro"] == nil ? nil : try counter(f, "thermopro", line: line),
            unassigned: f["unassigned"] == nil ? nil : try counter(f, "unassigned", line: line),
            jumps: f["jumps"] == nil ? nil : try counter(f, "jumps", line: line))
    }
}

/// `RECEPTION s1=<N>/<M> ... s5=<N>/<M>`: scans with a packet of the last `M` scans (`M` up to 24) for each
/// registry slot. `--` is an empty slot and gives `nil`.
public struct ReceptionMetrics: Equatable {
    public struct Rate: Equatable {
        /// A rate below this share counts as weak.
        public static let warnBelowPercent = 50
        public let received: Int
        public let scans: Int

        public var percent: Int { scans > 0 ? received * 100 / scans : 0 }
        public var isWeak: Bool { scans > 0 && received * 100 < Self.warnBelowPercent * scans }
    }

    public static let slotCount = 10
    /// One entry for each slot 1 to 10 (or 1 to 5 for older firmware).
    public let slots: [Rate?]

    public static func parse(line: String) throws -> ReceptionMetrics {
        let f = fieldMap(line)
        var slots: [Rate?] = []
        for i in 1...5 {
            guard let s = f["s\(i)"] else { throw ParseError.badLine(line) }
            if s == "--" { slots.append(nil); continue }
            let parts = s.split(separator: "/", omittingEmptySubsequences: false)
            guard parts.count == 2,
                  parts.allSatisfy({ !$0.isEmpty && $0.utf8.allSatisfy { $0 >= 0x30 && $0 <= 0x39 } }),
                  let n = Int(parts[0]), let m = Int(parts[1]), m >= 1, m <= 24, n <= m else { throw ParseError.badLine(line) }
            slots.append(Rate(received: n, scans: m))
        }
        for i in 6...slotCount {
            guard let s = f["s\(i)"] else { break }
            if s == "--" { slots.append(nil); continue }
            let parts = s.split(separator: "/", omittingEmptySubsequences: false)
            guard parts.count == 2,
                  parts.allSatisfy({ !$0.isEmpty && $0.utf8.allSatisfy { $0 >= 0x30 && $0 <= 0x39 } }),
                  let n = Int(parts[0]), let m = Int(parts[1]), m >= 1, m <= 24, n <= m else { throw ParseError.badLine(line) }
            slots.append(Rate(received: n, scans: m))
        }
        return ReceptionMetrics(slots: slots)
    }
}

/// `RESET reason=<TEXT> abnormal=<N|-->`.
public struct ResetMetrics: Equatable {
    /// Reset reasons that point to a fault (`ResetReasonCodec` of the firmware).
    public static let abnormalReasons: Set<String> = ["PANIC", "INT_WDT", "TASK_WDT", "WDT", "BROWNOUT"]
    public let reason: String
    /// Count of abnormal resets since the first boot, `nil` when the panel does not know it.
    public let abnormalCount: Int?

    public var isAbnormal: Bool { Self.isAbnormal(reason: reason) }

    public static func isAbnormal(reason: String) -> Bool { abnormalReasons.contains(reason) }

    public static func parse(line: String) throws -> ResetMetrics {
        let f = fieldMap(line)
        guard let reason = f["reason"], !reason.isEmpty else { throw ParseError.badLine(line) }
        return ResetMetrics(reason: reason, abnormalCount: try counter(f, "abnormal", line: line))
    }
}

/// `RTC trim=<N|--> drift_ppm=<N|-->`: the PCF85063A offset register (-64 to 63) and the drift rate of an interval of 24 h or more.
public struct RtcTrimMetrics: Equatable {
    public static let range = -64...63
    public let trim: Int?
    /// Drift rate in ppm; positive means a fast clock. `nil` without a figure of 24 h or more.
    public let driftPpm: Int?

    /// The panel can trim only with a drift figure of 3 ppm or more: a smaller rate rounds to 0 steps.
    public var canTrim: Bool { driftPpm.map { abs($0) >= 3 } ?? false }

    public static func parse(line: String) throws -> RtcTrimMetrics {
        let f = fieldMap(line)
        let trim = try signedCounter(f, "trim", line: line)
        if let trim, !range.contains(trim) { throw ParseError.badLine(line) }
        return RtcTrimMetrics(trim: trim, driftPpm: try signedCounter(f, "drift_ppm", line: line))
    }
}

/// `NTP ok=<0|1|--> failures=<N> age_s=<N|--> next_s=<N|-->`: state of the clock sync. `parse` gives `nil` for `ok=--`.
public struct NtpMetrics: Equatable {
    /// The panel shows a warning from this many failures in a row.
    public static let warnFailures = 3
    public let ok: Bool
    public let failures: Int
    public let ageSeconds: Int?
    public let nextSeconds: Int?

    public var isWarning: Bool { failures >= Self.warnFailures }

    public static func parse(line: String) throws -> NtpMetrics? {
        let f = fieldMap(line)
        guard let ok = f["ok"] else { throw ParseError.badLine(line) }
        if ok == "--" { return nil }
        guard ok == "0" || ok == "1" else { throw ParseError.badLine(line) }
        guard let failures = try counter(f, "failures", line: line) else { throw ParseError.badLine(line) }
        return NtpMetrics(ok: ok == "1", failures: failures, ageSeconds: try counter(f, "age_s", line: line),
                          nextSeconds: try counter(f, "next_s", line: line))
    }
}

/// `CHECKPOINT ok=<0|1|--> age_s=<N|--> bytes=<N>`: last state checkpoint write. `parse` gives `nil` for `ok=--`.
public struct CheckpointMetrics: Equatable {
    /// A checkpoint older than 2 hours shows a warning.
    public static let warnAgeSeconds = 7200
    public let ok: Bool
    public let ageSeconds: Int?
    public let bytes: Int

    public var isWarning: Bool { !ok || (ageSeconds ?? 0) > Self.warnAgeSeconds }

    public static func parse(line: String) throws -> CheckpointMetrics? {
        let f = fieldMap(line)
        guard let ok = f["ok"] else { throw ParseError.badLine(line) }
        let age = try counter(f, "age_s", line: line)
        guard let bytes = try counter(f, "bytes", line: line) else { throw ParseError.badLine(line) }
        if ok == "--" { return nil }
        guard ok == "0" || ok == "1" else { throw ParseError.badLine(line) }
        return CheckpointMetrics(ok: ok == "1", ageSeconds: age, bytes: bytes)
    }
}

/// `RUNTIME h=<N|--> samples=<N> cycles=<N.N|--> scan_saved_ms=<N>`.
public struct RuntimeMetrics: Equatable {
    /// Estimated remaining battery hours.
    public let hours: Double?
    public let samples: Int?
    public let cycles: Double?
    public let scanSavedMs: Int?

    public static func parse(line: String) throws -> RuntimeMetrics {
        let f = fieldMap(line)
        return RuntimeMetrics(
            hours: try decimal(f, "h", line: line), samples: try counter(f, "samples", line: line),
            cycles: try decimal(f, "cycles", line: line), scanSavedMs: try counter(f, "scan_saved_ms", line: line))
    }
}

/// `AWAKE last_ms=<N|--> avg_ms=<N|--> max_ms=<N|--> samples=<N>`.
public struct AwakeMetrics: Equatable {
    public let lastMs: Int?
    public let avgMs: Int?
    public let maxMs: Int?
    public let samples: Int?

    public static func parse(line: String) throws -> AwakeMetrics {
        let f = fieldMap(line)
        return AwakeMetrics(
            lastMs: try counter(f, "last_ms", line: line), avgMs: try counter(f, "avg_ms", line: line),
            maxMs: try counter(f, "max_ms", line: line), samples: try counter(f, "samples", line: line))
    }
}

/// `NOISE db=<N|--> band=<QUIET|MODERATE|LOUD> peak_db=<N|--> peak_hour=<N|--> events_sum=<N>`: the newest noise level,
/// its band and the peak of the day.
public struct NoiseMetrics: Equatable {
    public static let bands: Set<String> = ["QUIET", "MODERATE", "LOUD"]
    public static let maxDb = 140
    public static let maxHour = 23

    public let db: Int?
    public let band: String
    public let peakDb: Int?
    public let peakHour: Int?
    public let eventsSum: Int

    public static func parse(line: String) throws -> NoiseMetrics {
        let f = fieldMap(line)
        guard let band = f["band"], bands.contains(band) else { throw ParseError.badLine(line) }
        let db = try counter(f, "db", line: line)
        let peakDb = try counter(f, "peak_db", line: line)
        let peakHour = try counter(f, "peak_hour", line: line)
        guard let eventsSum = try counter(f, "events_sum", line: line) else { throw ParseError.badLine(line) }
        if let db, db > maxDb { throw ParseError.badLine(line) }
        if let peakDb, peakDb > maxDb { throw ParseError.badLine(line) }
        if let peakHour, peakHour > maxHour { throw ParseError.badLine(line) }
        return NoiseMetrics(db: db, band: band, peakDb: peakDb, peakHour: peakHour, eventsSum: eventsSum)
    }

    /// `<db> dB <band>` for the newest sample, `-- dB <band>` without one.
    public var levelText: String { "\(db.map(String.init) ?? "--") dB \(band)" }

    /// `peak <N> dB at <H>:00`, or `peak --` without a peak.
    public var peakText: String {
        guard let peakDb, let peakHour else { return "peak --" }
        return "peak \(peakDb) dB at \(peakHour):00"
    }
}

/// `CHIME repeat_h=<N> bits=<2 hex digits> last_s=<N|--> next_s=<N|-->`: the reminder timer of the panel chime.
public struct ChimeMetrics: Equatable {
    public static let maxRepeatHours = 24
    public let repeatHours: Int
    /// Alert bits that a reminder repeats.
    public let bits: Int
    public let lastS: Int?
    public let nextS: Int?
    /// Remaining seconds of a running `SNOOZE`; `nil` for `snooze_s=--` and for a line without the field (older firmware).
    public var snoozeS: Int? = nil

    public static func parse(line: String) throws -> ChimeMetrics {
        let f = fieldMap(line)
        guard let repeatHours = try counter(f, "repeat_h", line: line), repeatHours <= maxRepeatHours,
              let bitsText = f["bits"], bitsText.utf8.count == 2,
              bitsText.utf8.allSatisfy({ ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) || ($0 >= 0x41 && $0 <= 0x46) }),
              let bits = Int(bitsText, radix: 16) else { throw ParseError.badLine(line) }
        return ChimeMetrics(repeatHours: repeatHours, bits: bits,
                            lastS: try counter(f, "last_s", line: line), nextS: try counter(f, "next_s", line: line),
                            snoozeS: f["snooze_s"] == nil ? nil : try counter(f, "snooze_s", line: line))
    }

    /// `Muted for <H:MM>` (minutes rounded up, so 3540 s gives `0:59`) or `nil` without a running snooze.
    public var snoozeText: String? {
        guard let snoozeS, snoozeS > 0 else { return nil }
        let minutes = (snoozeS + 59) / 60
        return String(format: "Muted for %d:%02d", minutes / 60, minutes % 60)
    }

    /// `Reminder off`, `No reminder due` or `Next reminder in <H> h <M> min` (minutes rounded down).
    public var reminderText: String {
        if repeatHours == 0 { return "Reminder off" }
        guard bits != 0, let nextS else { return "No reminder due" }
        return "Next reminder in \(nextS / 3600) h \(nextS % 3600 / 60) min"
    }
}

/// `QUIET start_h=<H> end_h=<H> active=<0|1|--> night_interval_s=<N>`: quiet hours window, current state and night wake interval.
public struct QuietMetrics: Equatable {
    public static let maxHour = 23
    public let startHour: Int
    public let endHour: Int
    /// `nil` for `active=--` (invalid or stopped RTC time).
    public let active: Bool?
    public let nightIntervalS: Int

    public init(startHour: Int, endHour: Int, active: Bool?, nightIntervalS: Int) {
        self.startHour = startHour
        self.endHour = endHour
        self.active = active
        self.nightIntervalS = nightIntervalS
    }

    public static func parse(line: String) throws -> QuietMetrics {
        let f = fieldMap(line)
        guard let startHour = try counter(f, "start_h", line: line), startHour <= maxHour,
              let endHour = try counter(f, "end_h", line: line), endHour <= maxHour,
              let activeText = f["active"],
              let nightIntervalS = try counter(f, "night_interval_s", line: line) else { throw ParseError.badLine(line) }
        let active: Bool?
        switch activeText {
        case "0": active = false
        case "1": active = true
        case "--": active = nil
        default: throw ParseError.badLine(line)
        }
        return QuietMetrics(startHour: startHour, endHour: endHour, active: active, nightIntervalS: nightIntervalS)
    }

    /// `22:00 to 07:00`.
    public var windowText: String { String(format: "%02d:00 to %02d:00", startHour, endHour) }

    /// `active now`, `not active` or `--`.
    public var activeText: String {
        guard let active else { return "--" }
        return active ? "active now" : "not active"
    }

    /// `active`, `not active` or `--` for the report summary line.
    public var reportActiveText: String {
        guard let active else { return "--" }
        return active ? "active" : "not active"
    }

    /// `Night interval <N> s` or `Night interval off` for 0.
    public var nightIntervalText: String {
        nightIntervalS == 0 ? "Night interval off" : "Night interval \(nightIntervalS) s"
    }
}

/// `MEMORY free=<N> min=<N> largest=<N> psram=<N>` (bytes).
public struct MemoryMetrics: Equatable {
    /// `largest` below this value shows a warning.
    public static let lowLargestBytes = 16384

    public let free: Int
    public let min: Int
    public let largest: Int
    public let psram: Int

    public var isLow: Bool { largest < MemoryMetrics.lowLargestBytes }

    public static func parse(line: String) throws -> MemoryMetrics {
        let f = fieldMap(line)
        func value(_ key: String) throws -> Int {
            guard let v = try counter(f, key, line: line) else { throw ParseError.badLine(line) }
            return v
        }
        return MemoryMetrics(free: try value("free"), min: try value("min"), largest: try value("largest"),
                             psram: try value("psram"))
    }
}

/// `FRAME crc=<8 hex digits|--> skips=<N>`: CRC-32 of the last flushed frame and the skipped cycles in a row.
public struct FrameMetrics: Equatable {
    public let crc: UInt32
    public let skips: Int

    /// `nil` for `crc=--`; a missing or bad field throws `ParseError.badLine`.
    public static func parse(line: String) throws -> FrameMetrics? {
        let f = fieldMap(line)
        guard let crcText = f["crc"] else { throw ParseError.badLine(line) }
        guard let skips = try counter(f, "skips", line: line) else { throw ParseError.badLine(line) }
        if crcText == "--" { return nil }
        guard crcText.utf8.count == 8,
              crcText.utf8.allSatisfy({ ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) }),
              let crc = UInt32(crcText, radix: 16) else { throw ParseError.badLine(line) }
        return FrameMetrics(crc: crc, skips: skips)
    }
}

/// `WAKE cause=<POWER_ON|TIMER|KEY|OTHER> boots=<N> battery_interval_s=<N>`: the last wake cycle of the panel.
public struct WakeMetrics: Equatable {
    public static let causes: Set<String> = ["POWER_ON", "TIMER", "KEY", "OTHER"]
    public let cause: String
    public let boots: Int
    /// Sleep interval on battery power at the current RTC time, in seconds.
    public let batteryIntervalS: Int

    public init(cause: String, boots: Int, batteryIntervalS: Int) {
        self.cause = cause
        self.boots = boots
        self.batteryIntervalS = batteryIntervalS
    }

    /// True when the night interval is on and differs from `wake_interval_s`. False without a usable config.
    public func isNightInterval(config: ConfigReply?) -> Bool {
        guard let values = config?.values,
              let night = values["night_wake_interval_s"].flatMap({ Int($0) }), night != 0,
              let wake = values["wake_interval_s"].flatMap({ Int($0) }) else { return false }
        return batteryIntervalS != wake
    }

    /// A missing line is no error; `parse(lines:)` gives `nil` for it.
    public static func parse(lines: [String]) throws -> WakeMetrics? {
        guard let line = lines.first(where: { $0.hasPrefix("WAKE ") }) else { return nil }
        return try parse(line: line)
    }

    public static func parse(line: String) throws -> WakeMetrics {
        let f = fieldMap(line)
        guard let cause = f["cause"], causes.contains(cause),
              let boots = try counter(f, "boots", line: line),
              let interval = try counter(f, "battery_interval_s", line: line) else { throw ParseError.badLine(line) }
        return WakeMetrics(cause: cause, boots: boots, batteryIntervalS: interval)
    }
}

/// `LATCH vent=<3 hex> dry=<3 hex> batlow=<3 hex> stale=<3 hex> [wall=<3 hex> window=<3 hex> rxlow=<3 hex> drift=<3 hex> heat=<3 hex> stuck=<3 hex> cal=<3 hex>]`: the badge
/// latches of the panel. `wall`, `window`, `rxlow`, `drift`, `heat` and `stuck` come from newer firmware only.
/// `vent`, `dry`, `wall` and `window` use bit 0 for the onboard tile and bits 1 to 10 for the slots; `batlow` and `stale`
/// use bits 0 to 9 for the slots 1 to 10.
public struct LatchMetrics: Equatable {
    public static let sensorCount = 11
    public let ventilate: Int
    public let dry: Int
    public let batteryLow: Int
    public let stale: Int
    /// Wall humidity mask (`wall=`) and open window mask (`window=`): bit 0 onboard, bits 1 to 10 slots.
    /// `nil` when older firmware sends no such field.
    public let wall: Int?
    public let window: Int?
    /// Weak BLE signal mask (`rxlow=`): bits 0 to 9 are the slots 1 to 10. `nil` when older firmware sends no field.
    public let receptionLow: Int?
    /// Sensor drift mask (`drift=`): bit 0 onboard, bits 1 to 10 slots. `nil` when older firmware sends no field.
    public let drift: Int?
    /// Heat mask (`heat=`): bit 0 onboard, bits 1 to 10 slots. `nil` when older firmware sends no field.
    public let heat: Int?
    /// Frozen reading mask (`stuck=`): bit 0 onboard, bits 1 to 10 slots. `nil` when older firmware sends no field.
    public let stuck: Int?
    /// Calibration due mask (`cal=`): bit 0 onboard, bits 1 to 10 slots. `nil` when older firmware sends no field.
    public let calibrationDue: Int?

    public var hasBadges: Bool {
        ventilate != 0 || dry != 0 || batteryLow != 0 || stale != 0 || (wall ?? 0) != 0 || (window ?? 0) != 0
            || (receptionLow ?? 0) != 0
    }

    /// True when sensor 0 (onboard) or 1 to 10 (slot) drifts (`drift=` bit `sensor`). Other numbers give false.
    public func hasDrift(sensor: Int) -> Bool {
        guard (0..<Self.sensorCount).contains(sensor) else { return false }
        return (drift ?? 0) >> sensor & 1 == 1
    }

    /// True when sensor 0 (onboard) or 1 to 10 (slot) is hot (`heat=` bit `sensor`). Other numbers give false.
    public func hasHeat(sensor: Int) -> Bool {
        guard (0..<Self.sensorCount).contains(sensor) else { return false }
        return (heat ?? 0) >> sensor & 1 == 1
    }

    /// True when sensor 0 (onboard) or 1 to 10 (slot) sends a frozen reading (`stuck=` bit `sensor`). Other numbers give false.
    public func hasStuck(sensor: Int) -> Bool {
        guard (0..<Self.sensorCount).contains(sensor) else { return false }
        return (stuck ?? 0) >> sensor & 1 == 1
    }

    /// True when sensor 0 (onboard) or 1 to 10 (slot) needs a calibration (`cal=` bit `sensor`). Other numbers give false.
    public func hasCalibrationDue(sensor: Int) -> Bool {
        guard (0..<Self.sensorCount).contains(sensor) else { return false }
        return (calibrationDue ?? 0) >> sensor & 1 == 1
    }

    /// True when slot 1 to 10 has a weak BLE signal (`rxlow=` bit `slot - 1`). Other numbers give false.
    public func hasWeakSignal(slot: Int) -> Bool {
        guard (1...10).contains(slot) else { return false }
        return (receptionLow ?? 0) >> (slot - 1) & 1 == 1
    }

    /// A missing line is no error; `parse(lines:)` gives `nil` for it.
    public static func parse(lines: [String]) throws -> LatchMetrics? {
        guard let line = lines.first(where: { $0.hasPrefix("LATCH ") }) else { return nil }
        return try parse(line: line)
    }

    public static func parse(line: String) throws -> LatchMetrics {
        let f = fieldMap(line)
        func mask(_ key: String, max: Int) throws -> Int {
            guard let s = f[key], s.utf8.count == 3,
                  s.utf8.allSatisfy({ ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) || ($0 >= 0x41 && $0 <= 0x46) }),
                  let v = Int(s, radix: 16), v <= max else { throw ParseError.badLine(line) }
            return v
        }
        func optionalMask(_ key: String, max: Int = 0x7ff) throws -> Int? { f[key] == nil ? nil : try mask(key, max: max) }
        return LatchMetrics(
            ventilate: try mask("vent", max: 0x7ff), dry: try mask("dry", max: 0x7ff),
            batteryLow: try mask("batlow", max: 0x3ff), stale: try mask("stale", max: 0x3ff),
            wall: try optionalMask("wall"), window: try optionalMask("window"),
            receptionLow: try optionalMask("rxlow", max: 0x3ff), drift: try optionalMask("drift"),
            heat: try optionalMask("heat"), stuck: try optionalMask("stuck"),
            calibrationDue: try optionalMask("cal"))
    }

    /// Badge texts of sensor 0 (onboard) or 1 to 10 (slot), in the order `V`, `D`, `Wall`, `Window`, `BAT LOW`, `STALE`, `RX LOW`.
    /// The onboard sensor never gets `BAT LOW` or `STALE`; an unknown sensor has no badge.
    public func badges(forSensor sensor: Int) -> [String] {
        guard (0..<Self.sensorCount).contains(sensor) else { return [] }
        var out: [String] = []
        if ventilate >> sensor & 1 == 1 { out.append("V") }
        if dry >> sensor & 1 == 1 { out.append("D") }
        if (wall ?? 0) >> sensor & 1 == 1 { out.append("Wall") }
        if (window ?? 0) >> sensor & 1 == 1 { out.append("Window") }
        if sensor >= 1 {
            if batteryLow >> (sensor - 1) & 1 == 1 { out.append("BAT LOW") }
            if stale >> (sensor - 1) & 1 == 1 { out.append("STALE") }
            if hasWeakSignal(slot: sensor) { out.append("RX LOW") }
        }
        return out
    }
}

/// The commands that the refresh button of the diagnostics view sends, in this order.
public let diagnosticsRefreshCommands: [ConsoleCommand] = [.status, .version]

/// The hardware metrics of one `STATUS` reply. A line that the firmware does not send gives `nil`, no error.
public struct DiagnosticsReply: Equatable {
    public let shtc3: Shtc3Stats?
    public let ble: BleRejectMetrics?
    public let reset: ResetMetrics?
    public let runtime: RuntimeMetrics?
    public let awake: AwakeMetrics?
    public let reception: ReceptionMetrics?
    public let rtcTrim: RtcTrimMetrics?
    public let ntp: NtpMetrics?
    public let memory: MemoryMetrics?
    public let frame: FrameMetrics?
    public let checkpoint: CheckpointMetrics?
    public let wake: WakeMetrics?
    public let latch: LatchMetrics?
    public let noise: NoiseMetrics?
    public let chime: ChimeMetrics?
    public let quiet: QuietMetrics?

    public init(shtc3: Shtc3Stats?, ble: BleRejectMetrics?, reset: ResetMetrics?, runtime: RuntimeMetrics?,
                awake: AwakeMetrics?, reception: ReceptionMetrics?, rtcTrim: RtcTrimMetrics? = nil,
                ntp: NtpMetrics? = nil, memory: MemoryMetrics? = nil, frame: FrameMetrics? = nil,
                checkpoint: CheckpointMetrics? = nil, wake: WakeMetrics? = nil, latch: LatchMetrics? = nil,
                noise: NoiseMetrics? = nil, chime: ChimeMetrics? = nil, quiet: QuietMetrics? = nil) {
        self.shtc3 = shtc3
        self.ble = ble
        self.reset = reset
        self.runtime = runtime
        self.awake = awake
        self.reception = reception
        self.rtcTrim = rtcTrim
        self.ntp = ntp
        self.memory = memory
        self.frame = frame
        self.checkpoint = checkpoint
        self.wake = wake
        self.latch = latch
        self.noise = noise
        self.chime = chime
        self.quiet = quiet
    }

    /// `otherLines` of `StatusReply`. A present line with a bad counter throws `ParseError.badLine`.
    public static func parse(otherLines: [String: String]) throws -> DiagnosticsReply {
        DiagnosticsReply(
            shtc3: try otherLines["SHTC3"].map(Shtc3Stats.parse(line:)),
            ble: try otherLines["BLE"].map(BleRejectMetrics.parse(line:)),
            reset: try otherLines["RESET"].map(ResetMetrics.parse(line:)),
            runtime: try otherLines["RUNTIME"].map(RuntimeMetrics.parse(line:)),
            awake: try otherLines["AWAKE"].map(AwakeMetrics.parse(line:)),
            reception: try otherLines["RECEPTION"].map(ReceptionMetrics.parse(line:)),
            rtcTrim: try otherLines["RTC"].map(RtcTrimMetrics.parse(line:)),
            ntp: try otherLines["NTP"].flatMap(NtpMetrics.parse(line:)),
            memory: try otherLines["MEMORY"].map(MemoryMetrics.parse(line:)),
            frame: try otherLines["FRAME"].flatMap(FrameMetrics.parse(line:)),
            checkpoint: try otherLines["CHECKPOINT"].flatMap(CheckpointMetrics.parse(line:)),
            wake: try otherLines["WAKE"].map(WakeMetrics.parse(line:)),
            latch: try otherLines["LATCH"].map(LatchMetrics.parse(line:)),
            noise: try otherLines["NOISE"].map(NoiseMetrics.parse(line:)),
            chime: try otherLines["CHIME"].map(ChimeMetrics.parse(line:)),
            quiet: try otherLines["QUIET"].map(QuietMetrics.parse(line:)))
    }

    public static func parse(status: StatusReply) throws -> DiagnosticsReply {
        try parse(otherLines: status.otherLines)
    }
}

/// Verdict of one `SELFTEST` check.
public enum SelfTestState: String, Equatable, Sendable {
    case ok = "OK", fail = "FAIL", skip = "SKIP"
}

/// One `CHECK <name> <OK|FAIL|SKIP> <detail>` line of the `SELFTEST` reply.
public struct SelfTestCheck: Equatable, Identifiable, Sendable {
    public var id: String { name }
    public let name: String
    public let state: SelfTestState
    public let detail: String
}

/// Parsed `SELFTEST` reply (`BEGIN SELFTEST`, the `CHECK` lines, `END SELFTEST pass=<N> fail=<N>`).
public struct SelfTestReply: Equatable, Sendable {
    public let checks: [SelfTestCheck]
    public let pass: Int
    public let fail: Int

    /// True when no check failed and at least one check passed.
    public var passed: Bool { fail == 0 && pass > 0 }

    /// `lines` hold `BEGIN SELFTEST`, the checks and the `END SELFTEST` line, without the `CRC32` line.
    /// An unknown state, a bad line or counts that differ from the checks throw `ParseError.badLine`.
    public static func parse(lines: [String]) throws -> SelfTestReply {
        guard lines.first == "BEGIN SELFTEST" else { throw ParseError.missingLine("BEGIN SELFTEST") }
        var checks: [SelfTestCheck] = []
        var end: String?
        for line in lines.dropFirst() where !line.hasPrefix("CRC32") {
            if end != nil { throw ParseError.badLine(line) }
            if line.hasPrefix("END SELFTEST") { end = line; continue }
            let p = line.split(separator: " ", maxSplits: 3, omittingEmptySubsequences: false).map(String.init)
            guard p.count >= 3, p[0] == "CHECK", !p[1].isEmpty, let state = SelfTestState(rawValue: p[2]),
                  !checks.contains(where: { $0.name == p[1] }) else { throw ParseError.badLine(line) }
            checks.append(SelfTestCheck(name: p[1], state: state, detail: p.count == 4 ? p[3] : ""))
        }
        guard let end else { throw ParseError.missingLine("END SELFTEST") }
        let f = end.split(separator: " ").map(String.init)
        guard f.count == 4, f[1] == "SELFTEST", f[2].hasPrefix("pass="), f[3].hasPrefix("fail="),
              let pass = plainInt(String(f[2].dropFirst(5))), let fail = plainInt(String(f[3].dropFirst(5))),
              pass == checks.filter({ $0.state == .ok }).count, fail == checks.filter({ $0.state == .fail }).count
        else { throw ParseError.badLine(end) }
        return SelfTestReply(checks: checks, pass: pass, fail: fail)
    }
}
