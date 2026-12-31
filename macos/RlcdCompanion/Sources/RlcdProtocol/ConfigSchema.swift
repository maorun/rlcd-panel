import Foundation

public enum ConfigCategory: String, CaseIterable, Sendable {
    case climate = "Climate", alerts = "Alerts", power = "Power", sensors = "Sensors", ble = "BLE"
}

/// Value rule of one `config.ini` key. The rules follow `DeviceConfigParser`.
public enum ConfigValueKind: Equatable, Sendable {
    /// Whole number in `min...max`. `off` is one more accepted value outside the range (for example 0).
    case integer(min: Int, max: Int, off: Int? = nil)
    /// Decimal number in `min...max`. `off` is one more accepted value outside the range (for example 0).
    case decimal(min: Double, max: Double, off: Double? = nil)
    /// One of the listed texts.
    case enumeration([String])
    /// Whole number of `bits` bits.
    case bitMask(bits: Int)
    /// 1 to 12 characters of A-Z, 0-9, space and "-".
    case name
    /// `AA:BB:CC:DD:EE:FF`, not all zero, or empty (no fixed MAC).
    case mac
}

public struct ConfigEntry: Equatable, Sendable {
    public let key: String
    public let category: ConfigCategory
    public let kind: ConfigValueKind
    /// Text of the template value. Empty for a key without a default (names and MACs).
    public let defaultValue: String
    public let unit: String
    public let description: String
}

public enum ConfigValidationError: Error, Equatable, Sendable {
    case unknownKey
    case notANumber
    case notWhole
    case notMultiple(Int)
    case outOfRange(String)
    case notInList([String])
    case badName
    case badMac
    case zeroMac
    case duplicateMac

    public var text: String {
        switch self {
        case .unknownKey: return "Unknown key"
        case .notANumber: return "Not a number"
        case .notWhole: return "Whole number needed"
        case let .notMultiple(step): return "Multiple of \(step) needed"
        case let .outOfRange(range): return "Allowed: \(range)"
        case let .notInList(list): return "Allowed: " + list.joined(separator: ", ")
        case .badName: return "1 to 12 characters of A-Z, 0-9, space and -"
        case .badMac: return "Format AA:BB:CC:DD:EE:FF"
        case .zeroMac: return "MAC must not be all zero"
        case .duplicateMac: return "Another slot has this MAC"
        }
    }
}

/// One difference between two configurations.
public struct ConfigChange: Equatable, Sendable {
    public let key: String
    public let old: String
    public let new: String
    /// `key: old -> new`.
    public var text: String { "\(key): \(old.isEmpty ? "(empty)" : old) -> \(new.isEmpty ? "(empty)" : new)" }
}

/// One warning for valid keys that conflict (`DeviceConfigWarnings` of the firmware). It never blocks a `SET`.
public struct ConfigWarning: Equatable, Sendable, Identifiable {
    public var id: String { key + " " + reason }
    /// Key that the editor shows the warning beside.
    public let key: String
    /// `DOOR_IS_OUTDOOR`, `WALL_WITHOUT_OUTDOOR`, `NIGHT_SHORTER`, `OUTDOOR_ALERTS` or the text of a newer firmware.
    public let reason: String

    public init(key: String, reason: String) {
        self.key = key
        self.reason = reason
    }

    public var text: String {
        switch reason {
        case "DOOR_IS_OUTDOOR": return "door_ref_slot is the outdoor slot. Choose another reference slot."
        case "WALL_WITHOUT_OUTDOOR": return "WALL needs outdoor_slot. Set outdoor_slot or set wall_frsi_pct to 0."
        case "NIGHT_SHORTER": return "Shorter than wake_interval_s. The night scan then wakes more often."
        case "OUTDOOR_ALERTS": return "The outdoor tile feeds the freezer and mold alerts. Clear its bit."
        default: return "Conflict: \(reason)"
        }
    }
}

/// Schema of all keys of `DeviceConfigParser::KEYS`.
/// The array order is the fixed order of the batch `SET`. `ble_console` stands last: a lower level
/// makes the console read-only, so no `SET` may follow it.
public enum ConfigSchema {
    public static let maxLineBytes = 40

    private static func e(_ key: String, _ cat: ConfigCategory, _ kind: ConfigValueKind, _ def: String,
                          _ unit: String, _ text: String) -> ConfigEntry {
        ConfigEntry(key: key, category: cat, kind: kind, defaultValue: def, unit: unit, description: text)
    }

    public static let entries: [ConfigEntry] = {
        var out: [ConfigEntry] = [
            // Climate
            e("temp_offset_c", .climate, .decimal(min: -10, max: 10), "-1.9", "°C", "Add this value to the onboard temperature."),
            e("usb_temp_offset_c", .climate, .decimal(min: -5, max: 0), "0.0", "°C", "Add this value to the onboard temperature on USB power only."),
            e("rh_offset_pct", .climate, .decimal(min: -10, max: 10), "0.0", "%RH", "Add this value to the onboard humidity."),
            e("rh_gain", .climate, .decimal(min: 0.9, max: 1.1), "1.0", "", "Multiply the raw onboard humidity by this value before the offset. Steps of 0.002."),
            e("temp_unit", .climate, .enumeration(["C", "F"]), "C", "", "Show the temperature in Celsius or Fahrenheit. The card files and alerts stay in Celsius."),
            e("display_invert", .climate, .integer(min: 0, max: 1), "0", "", "0 is dark on light. 1 is light on dark."),
            e("freeze_alert_limit_c", .climate, .decimal(min: -20, max: 15), "0.0", "°C", "Start the freezer alert below this temperature."),
            e("mold_alert_limit_rh", .climate, .integer(min: 40, max: 95), "70", "%RH", "Count the hours above this humidity for the mold alert."),
            e("mold_alert_delay_h", .climate, .integer(min: 1, max: 12, off: 0), "0", "h", "Raise the humidity alert only when the newest hourly samples of the tile are also above the mold limit. 0 is off. A short shower gives no chime."),
            e("reception_low_pct", .climate, .integer(min: 30, max: 80, off: 0), "50", "%", "Show the R badge when the BLE reception rate of a slot falls below this value. The badge releases 20 % above it. 0 is off. Lower it for a far sensor."),
            e("dry_alert_delay_h", .climate, .integer(min: 1, max: 12, off: 0), "0", "h", "Set the dry air badge only when the newest hourly samples of the tile are also at or below the dry limit. 0 is off. A short dry spell gives no badge."),
            e("jump_limit_c", .climate, .decimal(min: 3, max: 20, off: 0), "8.0", "°C", "Hold a packet in the jump guard when it differs by more than this temperature from a stored reading younger than 10 minutes. 0 turns this check off. Raise it for a sensor in the sun or near a heater."),
            e("jump_limit_rh", .climate, .integer(min: 10, max: 50, off: 0), "25", "%RH", "Hold a packet in the jump guard when it differs by more than this humidity from a stored reading younger than 10 minutes. 0 turns this check off. With both jump limits 0 the guard is off."),
            e("drift_limit_c", .climate, .decimal(min: 0.3, max: 2), "0.5", "°C", "Set a sensor as drifting (OUTLIER in SPREAD and the S badge) when it deviates by more than this temperature from the median of all sensors. The badge releases 0.2 °C below it. Raise it for sensors of a lower class."),
            e("drift_limit_rh", .climate, .decimal(min: 2, max: 10), "3.0", "%RH", "Set a sensor as drifting (OUTLIER in SPREAD and the S badge) when it deviates by more than this humidity from the median of all sensors. The badge releases 1.0 %RH below it. Raise it for sensors of a lower class."),
            e("heat_alert_delay_h", .climate, .integer(min: 1, max: 12, off: 0), "0", "h", "Raise the heat alert only when the newest hourly readings of the tile also give a feels-like value at or above the heat limit. 0 is off. A short warm peak gives no chime."),
            e("freeze_alert_delay_h", .climate, .integer(min: 1, max: 12, off: 0), "0", "h", "Raise the freezer alert only when the newest hourly temperature samples of the tile are also at or below the freezer limit. 0 is off. A short cold stream, for example an open freezer door, gives no chime."),
            e("stuck_alert_h", .climate, .integer(min: 6, max: 48, off: 0), "0", "h", "Show the F badge on a tile whose hourly samples stay unchanged for this many hours while new packets arrive. 0 is off."),
            e("boot_display_mode", .climate, .enumeration(["0", "1", "2", "4", "5"]), "0", "", "Select the first view after a power-on. 0 is dashboard, 1 stats, 2 diagnostics, 4 climate chart, 5 week chart. 3 (spectrum) is not allowed because it needs the microphone. A timer or KEY wakeup keeps the current view."),
            e("calib_max_age_d", .climate, .integer(min: 90, max: 730, off: 0), "365", "d", "Calibration age limit. The SELFTEST row calib fails above it and the CAL line of the diagnostics view turns inverted. 0 is off."),
            e("rssi_low_dbm", .climate, .integer(min: -100, max: -70, off: 0), "0", "dBm", "Show the R badge also when the mean RSSI of 12 or more received scans of a slot falls below this value. The badge releases 5 dB above it. 0 is off."),
            e("tz_offset_min", .climate, .integer(min: -720, max: 840), "60", "min", "Time zone offset to UTC outside of DST in minutes. Use steps of 15. 60 is CET. The NTP sync uses it."),
            e("tz_eu_dst", .climate, .integer(min: 0, max: 1), "1", "", "1 applies the EU DST rule, 0 means no DST. The NTP sync uses it."),
            e("scan_interval_s", .power, .integer(min: 10, max: 300), "10", "s", "Set the time between two scans on USB power. 10 is the old fixed value. The stale timeout never falls below the largest of this key, wake_interval_s and night_wake_interval_s."),
        e("heat_alert_limit_c", .climate, .integer(min: 27, max: 45, off: 0), "0", "°C", "Start the heat alert at this feels-like temperature. 0 is off."),
            e("dry_alert_limit_rh", .climate, .integer(min: 20, max: 45, off: 0), "0", "%RH", "Show the dry air badge at or below this humidity. 0 is off."),
            e("window_drop_c", .climate, .decimal(min: 1, max: 5, off: 0), "0", "°C", "Show the W badge on a tile that falls by this temperature within 15 minutes. 0 is off. The badge ends when the tile rises by half the limit or after 2 hours."),
            e("wall_frsi_pct", .climate, .integer(min: 50, max: 95, off: 0), "0", "%", "Temperature factor of the outer wall for the WALL text of the stats view. Needs the outdoor slot. 0 is off."),
            e("ventilate_limit_rh", .climate, .integer(min: 50, max: 80), "60", "%RH", "Show the ventilation badge above this humidity."),
            // Alerts
            e("noise_alert_limit_db", .alerts, .integer(min: 40, max: 100, off: 0), "0", "dB", "Start the noise alert at this level. 0 is off."),
            e("chime_alert_mask", .alerts, .bitMask(bits: 8), "255", "", "Bit mask of the alerts that sound the chime. Bit 0 is freezer. Bit 7 is heat."),
            e("chime_volume_pct", .alerts, .integer(min: 0, max: 100), "0", "%", "Set the chime volume."),
            e("chime_repeat_h", .alerts, .integer(min: 0, max: 24), "0", "h", "Sound an active alert again after this time. 0 is off."),
            e("quiet_hours_start_hour", .alerts, .integer(min: 0, max: 23), "22", "h", "Set the first hour of the quiet hours."),
            e("quiet_hours_end_hour", .alerts, .integer(min: 0, max: 23), "7", "h", "Set the last hour of the quiet hours."),
            e("climate_alert_tiles", .alerts, .bitMask(bits: 11), "2047", "", "Bit mask of the tiles that feed the freezer and mold alerts. Bit 0 is onboard. Bits 1 to 10 are the slots."),
            e("sensor_battery_limit_pct", .alerts, .integer(min: 0, max: 50), "10", "%", "Show BAT LOW at or below this sensor battery level. 0 is off."),
            // Power
            e("wake_interval_s", .power, .integer(min: 30, max: 900), "60", "s", "Set the time between two scans on battery power."),
            e("night_wake_interval_s", .power, .integer(min: 60, max: 1800, off: 0), "0", "s", "Set the time between two scans in the quiet hours. 0 uses wake_interval_s."),
            e("battery_offset_mv", .power, .integer(min: -300, max: 300), "0", "mV", "Add this value to the cell voltage."),
            e("sensor_stale_min", .power, .integer(min: 5, max: 240), "30", "min", "Mark a sensor as stale after this time without a packet."),
            e("slot_release_h", .power, .integer(min: 0, max: 168), "0", "h", "Release a slot without a fixed MAC after this time without a packet. 0 is off."),
            e("ntp_sync_interval_h", .power, .integer(min: 6, max: 168), "24", "h", "Set the time between two NTP syncs."),
            e("log_retention_months", .power, .integer(min: 0, max: 120), "0", "months", "Keep the log files for this time. 0 keeps all files."),
            // Sensors
            e("mic_spl_offset_db", .sensors, .decimal(min: -20, max: 20), "0.0", "dB", "Add this value to the microphone level."),
            e("outdoor_slot", .sensors, .integer(min: 0, max: 10), "0", "", "Select the outdoor slot for the ventilation advice. 0 is off."),
            e("door_ref_slot", .sensors, .integer(min: 0, max: 10), "0", "", "Reference slot for door ventilation of slot 1. 0 is off."),
        ]
        for n in 1...10 {
            out.append(e("slot\(n)_temp_offset_c", .sensors, .decimal(min: -5, max: 5), "0.0", "°C", "Add this value to the slot \(n) temperature."))
        }
        for n in 1...10 {
            out.append(e("slot\(n)_rh_offset_pct", .sensors, .decimal(min: -10, max: 10), "0.0", "%RH", "Add this value to the slot \(n) humidity."))
        }
        for n in 1...10 {
            out.append(e("slot\(n)_rh_gain", .sensors, .decimal(min: 0.9, max: 1.1), "1.0", "", "Multiply the raw slot \(n) humidity by this value before the offset. Steps of 0.002."))
        }
        out.append(e("onboard_name", .sensors, .name, "", "", "Name of the onboard tile."))
        for n in 1...10 { out.append(e("slot\(n)_name", .sensors, .name, "", "", "Name of the slot \(n) tile.")) }
        for n in 1...10 {
            out.append(e("slot\(n)_mac", .sensors, .mac, "", "", "Fixed MAC of slot \(n). Empty means no fixed MAC."))
        }
        out.append(e("slot_auto_assign", .sensors, .integer(min: 0, max: 1), "1", "", "1 gives the first free slot to each new sensor MAC. 0 lets only a slot with a fixed MAC take a reading."))
        out.append(e("auto_assign_min_rssi", .sensors, .integer(min: -100, max: -40, off: 0), "0", "dBm", "A new sensor MAC with a weaker RSSI gets no free slot. 0 is off. Slots that hold the MAC and fixed MAC slots ignore it."))
        for i in 1...10 {
            out.append(e("slot\(i)_enabled", .sensors, .integer(min: 0, max: 1), "1", "", "1 enables sensor slot \(i), 0 disables and hides it."))
        }
        // BLE
        out.append(e("ble_broadcast_enabled", .ble, .integer(min: 0, max: 1), "1", "", "Send the telemetry frame after each scan. 0 is off."))
        out.append(e("ble_console", .ble, .integer(min: 0, max: 2), "0", "", "BLE console on USB power. 1 allows read commands. 2 also allows SET."))
        return out
    }()

    public static let keys: [String] = entries.map(\.key)
    /// Keys in the order of `DeviceConfigParser::KEYS`. The event `CONFIG_SET` stores the index in this order.
    public static let firmwareKeys: [String] = [
        "temp_offset_c", "rh_offset_pct", "freeze_alert_limit_c",
        "mold_alert_limit_rh", "chime_volume_pct", "quiet_hours_start_hour",
        "quiet_hours_end_hour", "mic_spl_offset_db", "log_retention_months",
        "noise_alert_limit_db", "chime_alert_mask", "ntp_sync_interval_h",
        "wake_interval_s", "sensor_stale_min", "display_invert",
        "climate_alert_tiles", "battery_offset_mv", "outdoor_slot",
        "ventilate_limit_rh", "sensor_battery_limit_pct", "slot1_temp_offset_c",
        "slot2_temp_offset_c", "slot3_temp_offset_c", "slot1_rh_offset_pct",
        "slot2_rh_offset_pct", "slot3_rh_offset_pct", "onboard_name",
        "slot1_name", "slot2_name", "slot3_name",
        "slot1_mac", "slot2_mac", "slot3_mac",
        "slot_release_h", "night_wake_interval_s", "temp_unit",
        "chime_repeat_h", "heat_alert_limit_c", "ble_broadcast_enabled",
        "ble_console", "slot4_name", "slot5_name",
        "slot4_mac", "slot5_mac", "slot4_temp_offset_c",
        "slot5_temp_offset_c", "slot4_rh_offset_pct", "slot5_rh_offset_pct",
        "usb_temp_offset_c", "dry_alert_limit_rh", "rh_gain",
        "slot1_rh_gain", "slot2_rh_gain", "slot3_rh_gain",
        "slot4_rh_gain", "slot5_rh_gain", "door_ref_slot",
        "slot6_name", "slot7_name", "slot8_name", "slot9_name", "slot10_name",
        "slot6_mac", "slot7_mac", "slot8_mac", "slot9_mac", "slot10_mac",
        "slot6_temp_offset_c", "slot7_temp_offset_c", "slot8_temp_offset_c",
        "slot9_temp_offset_c", "slot10_temp_offset_c",
        "slot6_rh_offset_pct", "slot7_rh_offset_pct", "slot8_rh_offset_pct",
        "slot9_rh_offset_pct", "slot10_rh_offset_pct",
        "slot6_rh_gain", "slot7_rh_gain", "slot8_rh_gain", "slot9_rh_gain", "slot10_rh_gain",
        "wall_frsi_pct", "slot_auto_assign",
        "slot1_enabled", "slot2_enabled", "slot3_enabled", "slot4_enabled", "slot5_enabled",
        "slot6_enabled", "slot7_enabled", "slot8_enabled", "slot9_enabled", "slot10_enabled",
        "auto_assign_min_rssi", "window_drop_c", "mold_alert_delay_h",
        "reception_low_pct", "dry_alert_delay_h", "jump_limit_c", "jump_limit_rh",
        "drift_limit_c", "drift_limit_rh", "heat_alert_delay_h", "freeze_alert_delay_h", "stuck_alert_h", "boot_display_mode", "calib_max_age_d", "rssi_low_dbm", "tz_offset_min", "tz_eu_dst", "scan_interval_s",
    ]
    private static let index: [String: Int] = Dictionary(uniqueKeysWithValues: keys.enumerated().map { ($1, $0) })

    public static func entry(for key: String) -> ConfigEntry? { index[key].map { entries[$0] } }
    public static func entries(in category: ConfigCategory) -> [ConfigEntry] { entries.filter { $0.category == category } }

    /// Number grammar of `DeviceConfigParser::parseNumber`: optional sign, digits, optional `.` and digits,
    /// at most 15 characters. No exponent, no trailing text.
    static func parseNumber(_ s: String) -> Double? {
        let b = Array(s.utf8)
        guard !b.isEmpty, b.count <= 15 else { return nil }
        var i = 0
        if b[i] == UInt8(ascii: "+") || b[i] == UInt8(ascii: "-") { i += 1 }
        let intStart = i
        while i < b.count, (48...57).contains(b[i]) { i += 1 }
        guard i > intStart else { return nil }
        if i < b.count, b[i] == UInt8(ascii: ".") {
            i += 1
            let fracStart = i
            while i < b.count, (48...57).contains(b[i]) { i += 1 }
            guard i > fracStart else { return nil }
        }
        guard i == b.count else { return nil }
        return Double(s)
    }

    private static func isMac(_ s: String) -> Bool {
        let b = Array(s.utf8)
        guard b.count == 17 else { return false }
        for i in 0..<17 {
            if i % 3 == 2 {
                if b[i] != UInt8(ascii: ":") { return false }
            } else if !Character(UnicodeScalar(b[i])).isHexDigit { return false }
        }
        return true
    }

    private static func isName(_ s: String) -> Bool {
        let n = s.utf8.count
        guard (1...12).contains(n) else { return false }
        // The parser trims the value, so a leading or trailing space would not stay.
        guard s.first != " ", s.last != " " else { return false }
        return s.utf8.allSatisfy { ($0 >= 65 && $0 <= 90) || ($0 >= 48 && $0 <= 57) || $0 == 32 || $0 == 45 }
    }

    /// Returns `nil` for a value that `DeviceConfigParser` accepts. Checks one key; a MAC that two slots
    /// hold is a check of the whole set (`problems(values:)`).
    public static func validate(key: String, value: String) -> ConfigValidationError? {
        guard let entry = entry(for: key) else { return .unknownKey }
        switch entry.kind {
        case let .integer(lo, hi, off):
            if let error = validateInteger(value, lo: lo, hi: hi, off: off) { return error }
            if let step = steps[key], let v = parseNumber(value), Int(v) % step != 0 { return .notMultiple(step) }
            return nil
        case let .bitMask(bits):
            return validateInteger(value, lo: 0, hi: (1 << bits) - 1, off: nil)
        case let .decimal(lo, hi, off):
            guard let v = parseNumber(value) else { return .notANumber }
            if v >= lo && v <= hi { return nil }
            if let off, v == off { return nil }
            let range = "\(fmt(lo)) to \(fmt(hi))"
            return .outOfRange(off.map { "\(fmt($0)) or \(range)" } ?? range)
        case let .enumeration(list):
            return list.contains(value) ? nil : .notInList(list)
        case .name:
            return isName(value) ? nil : .badName
        case .mac:
            if value.isEmpty { return nil }
            guard isMac(value) else { return .badMac }
            return value.uppercased() == "00:00:00:00:00:00" ? .zeroMac : nil
        }
    }

    /// Keys whose integer value must be a multiple of a step. `DeviceConfigParser` rejects the others.
    private static let steps: [String: Int] = ["tz_offset_min": 15]

    private static func validateInteger(_ value: String, lo: Int, hi: Int, off: Int?) -> ConfigValidationError? {
        guard let v = parseNumber(value) else { return .notANumber }
        guard v == v.rounded() else { return .notWhole }
        let i = Int(v)
        if i >= lo && i <= hi { return nil }
        if let off, i == off { return nil }
        let range = off.map { "\($0) or \(lo) to \(hi)" } ?? "\(lo) to \(hi)"
        return .outOfRange(range)
    }

    private static func fmt(_ d: Double) -> String { d == d.rounded() ? String(Int(d)) : String(d) }

    /// Problem texts by key for the values that the user changed (`values` holds the new values).
    /// A problem is a failed validation, a duplicate fixed MAC, or a `SET` line that the console cannot
    /// take (white space, empty value or more than 40 bytes).
    public static func problems(changes: [ConfigChange], allValues: [String: String] = [:]) -> [String: String] {
        var out: [String: String] = [:]
        for c in changes {
            if let err = validate(key: c.key, value: c.new) {
                out[c.key] = err.text
            } else if ConsoleCommand.set(key: c.key, value: c.new).line == nil {
                if c.new.contains(" ") {
                    out[c.key] = "A space in the value is not supported over the console"
                } else {
                    out[c.key] = c.new.isEmpty ? "Empty value not supported" : "Command line not valid or above \(maxLineBytes) bytes"
                }
            }
        }
        // The firmware rejects a MAC that another slot holds at that moment. Replay the batch order.
        var macs: [String: String] = [:]
        for n in 1...10 { macs["slot\(n)_mac"] = (allValues["slot\(n)_mac"] ?? "").uppercased() }
        for n in 1...10 {
            let key = "slot\(n)_mac"
            guard let c = changes.first(where: { $0.key == key }) else { continue }
            let value = c.new.uppercased()
            if !value.isEmpty, validate(key: key, value: value) == nil,
               macs.contains(where: { $0.key != key && $0.value == value }) {
                out[key] = ConfigValidationError.duplicateMac.text + ". Clear the other slot first."
            }
            macs[key] = value
        }
        return out
    }

    /// Value of `key` in a configuration; a key that the reply lacks has the schema default.
    private static func current(_ key: String, _ values: [String: String]) -> String {
        values[key] ?? entry(for: key)?.defaultValue ?? ""
    }

    private static func sameValue(_ entry: ConfigEntry, _ a: String, _ b: String) -> Bool {
        switch entry.kind {
        case .integer, .decimal, .bitMask:
            if let x = parseNumber(a), let y = parseNumber(b) { return x == y }
            return a == b
        case .mac: return a.uppercased() == b.uppercased()
        default: return a == b
        }
    }

    /// Differences from `old` to `new` in schema order. Keys outside the schema are ignored.
    public static func diff(old: ConfigReply, new: ConfigReply) -> [ConfigChange] {
        diff(old: old.values, new: new.values)
    }

    public static func diff(old: [String: String], new: [String: String]) -> [ConfigChange] {
        entries.compactMap { entry in
            let o = current(entry.key, old), n = current(entry.key, new)
            return sameValue(entry, o, n) ? nil : ConfigChange(key: entry.key, old: o, new: n)
        }
    }

    /// Slots (1 to 10) that have a `slotN_name` but no usable `slotN_mac`. The panel binds a name to a MAC, so
    /// such a name shows for no sensor. Empty without a `CONFIG` reply.
    public static func unboundNames(config: ConfigReply?) -> [Int] {
        guard let config else { return [] }
        return SlotAssignment.slots.filter { slot in
            !(config.values["slot\(slot)_name"] ?? "").isEmpty
                && ConfigReply.normalizedMac(config.values["slot\(slot)_mac"]) == nil
        }
    }

    public static func unboundNameWarning(slot: Int) -> String {
        "Name of slot \(slot) has no MAC. Assign the sensor in the scanner."
    }

    /// The four rules of `DeviceConfigWarnings::collect` in the firmware order, on `values` (a key that the map
    /// lacks has the schema default). A value that is no whole number skips its rules. No rule blocks a `SET`.
    public static func warnings(values: [String: String]) -> [ConfigWarning] {
        func int(_ key: String) -> Int? {
            let v = current(key, values)
            guard let d = parseNumber(v), d == d.rounded(), abs(d) < 1e9 else { return nil }
            return Int(d)
        }
        var out: [ConfigWarning] = []
        let outdoor = int("outdoor_slot"), door = int("door_ref_slot")
        if let door, let outdoor, door != 0, door == outdoor {
            out.append(ConfigWarning(key: "door_ref_slot", reason: "DOOR_IS_OUTDOOR"))
        }
        if let wall = int("wall_frsi_pct"), let outdoor, wall != 0, outdoor == 0 {
            out.append(ConfigWarning(key: "wall_frsi_pct", reason: "WALL_WITHOUT_OUTDOOR"))
        }
        if let night = int("night_wake_interval_s"), let wake = int("wake_interval_s"), night != 0, night < wake {
            out.append(ConfigWarning(key: "night_wake_interval_s", reason: "NIGHT_SHORTER"))
        }
        // Bit 0 of climate_alert_tiles is the onboard tile, bit i is slot i.
        if let outdoor, let tiles = int("climate_alert_tiles"), (1...10).contains(outdoor), tiles >= 0,
           (tiles >> outdoor) & 1 == 1 {
            out.append(ConfigWarning(key: "climate_alert_tiles", reason: "OUTDOOR_ALERTS"))
        }
        return out
    }

    /// Warnings of the form: the four rules on the edited values. With no edit, `WARN` lines of the reply with a
    /// reason that this schema does not know (a newer firmware) join them, because only the firmware can calculate those.
    /// `draft` holds only values that differ from the reply (the editor drops an equal edit).
    public static func warnings(config: ConfigReply, draft: [String: String]) -> [ConfigWarning] {
        let own = warnings(values: config.values.merging(draft) { _, new in new })
        guard draft.isEmpty else { return own }
        let known = Set(knownWarningReasons)
        return own + config.warnings.filter { !known.contains($0.reason) && !own.contains($0) }
    }

    static let knownWarningReasons = ["DOOR_IS_OUTDOOR", "WALL_WITHOUT_OUTDOOR", "NIGHT_SHORTER", "OUTDOOR_ALERTS"]

    /// `SET` commands for the changes, in the fixed schema order.
    public static func batch(for changes: [ConfigChange]) -> [ConsoleCommand] {
        changes.filter { index[$0.key] != nil }
            .sorted { index[$0.key]! < index[$1.key]! }
            .map { .set(key: $0.key, value: $0.new) }
    }
}

/// Runs a batch: the `SET` commands, then one `CONFIG`. With two to `maxBatchKeys` keys the batch asks for the firmware batch
/// mode first (`SET BEGIN`). On `OK` each `SET` only queues (`OK QUEUED <key>`) and `SET COMMIT` writes all keys in one file
/// write; the keys count as applied after the `OK SET COMMIT` reply. On `ERR` (an older firmware, or `ERR READ_ONLY`) the
/// old single `SET` lines follow. The first `ERR` reply to a `SET` drops the remaining `SET` commands (in batch mode
/// `SET ABORT` drops the queue). The final `CONFIG` still runs, so the form shows the panel state.
public struct ConfigBatch: Equatable {
    /// The firmware queue holds 32 keys.
    public static let maxBatchKeys = 32

    public private(set) var pending: [ConsoleCommand]
    public private(set) var applied: [String] = []
    /// Key and reply text of the first failed `SET` (`SET COMMIT` for a failed commit).
    public private(set) var failure: (key: String, reply: String)?
    /// True after `OK` to `SET BEGIN`: the keys queue on the panel until `SET COMMIT`.
    public private(set) var usesBatchMode = false
    private var current: ConsoleCommand?
    private var allowBatchMode: Bool
    private var started = false
    private var queuedKeys: [String] = []
    private var commitSent = false

    public static func == (l: ConfigBatch, r: ConfigBatch) -> Bool {
        l.pending == r.pending && l.applied == r.applied && l.current == r.current && l.configFailed == r.configFailed
            && l.failure?.key == r.failure?.key && l.failure?.reply == r.failure?.reply
            && l.usesBatchMode == r.usesBatchMode && l.queuedKeys == r.queuedKeys && l.commitSent == r.commitSent
            && l.started == r.started && l.allowBatchMode == r.allowBatchMode
    }

    public init(changes: [ConfigChange], batchMode: Bool = true) {
        pending = ConfigSchema.batch(for: changes) + [.config]
        allowBatchMode = batchMode
    }

    /// A batch of ready `SET` commands in the given order, then one `CONFIG`.
    public init(commands: [ConsoleCommand], batchMode: Bool = true) {
        pending = commands + [.config]
        allowBatchMode = batchMode
    }

    public var isFinished: Bool { pending.isEmpty && current == nil }

    private var setCount: Int {
        pending.filter { if case .set = $0 { return true } else { return false } }.count
    }

    /// The next command to send, or `nil` when the batch is done or a reply is open.
    public mutating func next() -> ConsoleCommand? {
        guard current == nil, !pending.isEmpty else { return nil }
        if !started {
            started = true
            if allowBatchMode, (2...Self.maxBatchKeys).contains(setCount) {
                current = .setBegin
                return current
            }
        }
        if usesBatchMode, !commitSent, failure == nil, pending.first == .config {
            commitSent = true
            current = .setCommit
            return current
        }
        current = pending.removeFirst()
        return current
    }

    /// Takes the status reply (`OK SET <key>`, `OK QUEUED <key>` or `ERR <reason>`) of the running command.
    public mutating func receive(status: String) {
        if current == .config {
            current = nil
            if status.hasPrefix("ERR") { configFailed = true }
            return
        }
        if current == .setBegin {
            current = nil
            if status.hasPrefix("OK") {
                usesBatchMode = true
            } else if status == "ERR CORRUPT" || status == "ERR UNEXPECTED_REPLY" {
                // The reply is lost: the panel may hold a queue, and single SET lines would only queue there.
                if failure == nil { failure = ("SET BEGIN", status) }
                pending = [.setAbort, .config]
            } // any other status: the single SET lines follow
            return
        }
        if current == .setAbort {
            current = nil // the queue is gone or times out on the panel
            return
        }
        if current == .setCommit {
            current = nil
            if status.hasPrefix("ERR") || !status.hasPrefix("OK") {
                if failure == nil { failure = ("SET COMMIT", status) }
                pending = [.setAbort, .config] // a failed write keeps the queue on the panel
            } else {
                applied = queuedKeys
            }
            return
        }
        guard case let .set(key, _)? = current else { return }
        current = nil
        if status.hasPrefix("ERR") {
            if failure == nil { failure = (key, status) }
            pending = usesBatchMode ? [.setAbort, .config] : pending.filter { $0 == .config }
        } else if usesBatchMode != status.hasPrefix("OK QUEUED") {
            // Batch mode needs `OK QUEUED`: a plain `OK SET` means the queue expired and the key was written alone.
            // Single mode must not see `OK QUEUED`: a queue of an earlier run is open and nothing was written.
            if failure == nil { failure = (key, "ERR BATCH_STATE") }
            pending = [.setAbort, .config]
        } else if usesBatchMode {
            if !queuedKeys.contains(key) { queuedKeys.append(key) } // applied only after SET COMMIT
        } else {
            applied.append(key)
        }
    }

    /// Set when the final `CONFIG` got an `ERR` reply.
    public private(set) var configFailed = false

    /// The running `CONFIG` is done.
    public mutating func receiveFrame() {
        if current == .config { current = nil }
    }

    public var summary: String {
        if configFailed { return "Applied \(applied.count). CONFIG refresh failed" }
        if let f = failure { return "Stopped at \(f.key): \(f.reply). Applied: \(applied.count)" }
        return "Applied \(applied.count) setting" + (applied.count == 1 ? "" : "s")
    }
}
