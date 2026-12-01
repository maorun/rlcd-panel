import Foundation

/// Reply of `CALIB N`: the reference sensor, the compared sensors, the skipped sensors and the proposed offsets.
public struct CalibrationReply: Equatable, Sendable {
    public struct Sensor: Equatable, Sendable {
        public let name: String
        public let hours: Int
        /// Active offsets of `config.ini`.
        public let tempOffset: Double
        public let rhOffset: Double
        /// Mean difference to the reference (sensor minus reference).
        public let tempDiff: Double
        public let rhDiff: Double
    }

    public struct Skipped: Equatable, Sendable {
        public let name: String
        public let hours: Int
    }

    /// `SKIP <name> stale` or `SKIP <name> outdoor`: a stale slot and the outdoor slot get no `SENSOR` line and no proposal.
    public struct Excluded: Equatable, Sendable {
        public enum Reason: String, Equatable, Sendable { case stale, outdoor }
        public let name: String
        public let reason: Reason
    }

    /// One `key=value` line for `config.ini`.
    public struct Proposal: Equatable, Sendable {
        public let key: String
        public let value: String
    }

    /// The `USB` line after the onboard `SENSOR` line: hours on USB and on battery power.
    public struct UsbSplit: Equatable, Sendable {
        public let usbHours: Int
        public let batHours: Int
        /// Active `usb_temp_offset_c`.
        public let usbTempOffset: Double
        /// USB mean difference minus battery mean difference; `nil` (`--`) below 3 USB or 3 battery hours.
        public let usbTempDiff: Double?
    }

    public let reference: String
    public let sensors: [Sensor]
    public let skipped: [Skipped]
    public let excluded: [Excluded]
    /// `nil` when the reply has no `USB` line, for example for `CALIB 0` or an onboard sensor with too few common hours.
    public let usb: UsbSplit?
    /// Only keys that `ConfigSchema.validate` accepts with the proposed value.
    public let proposals: [Proposal]

    init(reference: String, sensors: [Sensor], skipped: [Skipped], excluded: [Excluded] = [], usb: UsbSplit?, proposals: [Proposal]) {
        self.reference = reference
        self.sensors = sensors
        self.skipped = skipped
        self.excluded = excluded
        self.usb = usb
        self.proposals = proposals
    }

    /// Parses the lines of a `CALIB` frame (a `BEGIN` line is allowed). Needs the `REFERENCE` line.
    public static func parse(lines: [String]) throws -> CalibrationReply {
        var reference: String?
        var sensors: [Sensor] = []
        var skipped: [Skipped] = []
        var excluded: [Excluded] = []
        var proposals: [Proposal] = []
        var usb: UsbSplit?
        for line in lines {
            if line.hasPrefix("USB ") {
                usb = try usbSplit(line)
            } else if line.hasPrefix("REFERENCE ") {
                let name = String(line.dropFirst(10))
                guard !name.isEmpty, !name.contains(" ") else { throw ParseError.badLine(line) }
                reference = name
            } else if line.hasPrefix("SENSOR ") {
                sensors.append(try sensor(line))
            } else if line.hasPrefix("SKIP ") {
                let words = line.split(separator: " ")
                if words.count == 3, let reason = Excluded.Reason(rawValue: String(words[2])) {
                    excluded.append(Excluded(name: String(words[1]), reason: reason))
                } else {
                    guard words.count == 3, let hours = hours(fields(line)["hours"]) else { throw ParseError.badLine(line) }
                    skipped.append(Skipped(name: String(words[1]), hours: hours))
                }
            } else if let eq = line.firstIndex(of: "="), !line.contains(" ") {
                let key = String(line[..<eq]), value = String(line[line.index(after: eq)...])
                if isOffsetKey(key), ConfigSchema.validate(key: key, value: value) == nil {
                    proposals.removeAll { $0.key == key } // the last line of a key wins
                    proposals.append(Proposal(key: key, value: value))
                }
            }
        }
        guard let reference else { throw ParseError.missingLine("REFERENCE") }
        return CalibrationReply(reference: reference, sensors: sensors, skipped: skipped, excluded: excluded, usb: usb, proposals: proposals)
    }

    private static func isOffsetKey(_ key: String) -> Bool {
        key.hasSuffix("temp_offset_c") || key.hasSuffix("rh_offset_pct")
    }

    static func fields(_ line: String) -> [String: String] {
        var out: [String: String] = [:]
        for part in line.split(separator: " ").dropFirst() {
            if let eq = part.firstIndex(of: "=") { out[String(part[..<eq])] = String(part[part.index(after: eq)...]) }
        }
        return out
    }

    static func hours(_ s: String?) -> Int? {
        guard let s, !s.isEmpty, s.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }) else { return nil }
        return Int(s)
    }

    /// Plain decimal text with an optional minus sign; `nan`, `inf`, a plus sign and hex floats are bad.
    static func decimal(_ s: String?) -> Double? {
        guard let s, !s.isEmpty else { return nil }
        let body = s.hasPrefix("-") ? s.dropFirst() : Substring(s)
        let parts = body.split(separator: ".", omittingEmptySubsequences: false)
        guard (1...2).contains(parts.count),
              parts.allSatisfy({ !$0.isEmpty && $0.utf8.allSatisfy { $0 >= 0x30 && $0 <= 0x39 } }),
              let d = Double(s), d.isFinite else { return nil }
        return d
    }

    private static func sensor(_ line: String) throws -> Sensor {
        let words = line.split(separator: " ")
        let f = fields(line)
        guard words.count == 7, let h = hours(f["hours"]), let to = decimal(f["temp_offset"]),
              let ro = decimal(f["rh_offset"]), let td = decimal(f["temp_diff"]), let rd = decimal(f["rh_diff"])
        else { throw ParseError.badLine(line) }
        return Sensor(name: String(words[1]), hours: h, tempOffset: to, rhOffset: ro, tempDiff: td, rhDiff: rd)
    }

    private static func usbSplit(_ line: String) throws -> UsbSplit {
        let f = fields(line)
        guard line.split(separator: " ").count == 5, let uh = hours(f["hours"]), let bh = hours(f["bat_hours"]),
              let offset = decimal(f["usb_temp_offset"]), let diffText = f["usb_temp_diff"] else {
            throw ParseError.badLine(line)
        }
        if diffText == "--" { return UsbSplit(usbHours: uh, batHours: bh, usbTempOffset: offset, usbTempDiff: nil) }
        guard let diff = decimal(diffText) else { throw ParseError.badLine(line) }
        return UsbSplit(usbHours: uh, batHours: bh, usbTempOffset: offset, usbTempDiff: diff)
    }

    /// Config changes for the selected proposal keys against the active values (`current`).
    /// A proposal that equals the active value gives no change. Without a `CONFIG` reply (`current == nil`)
    /// the active values are unknown, so each selected proposal is a change.
    public func changes(selecting keys: Set<String>, current: [String: String]?) -> [ConfigChange] {
        let chosen = proposals.filter { keys.contains($0.key) }
        guard let current else { return chosen.map { ConfigChange(key: $0.key, old: "", new: $0.value) } }
        var merged = current
        for p in chosen { merged[p.key] = p.value }
        return ConfigSchema.diff(old: current, new: merged)
    }
}

/// Reply of `SALT N`: the check of one sensor in a closed box with saturated sodium chloride.
public struct SaltReply: Equatable, Sendable {
    public struct Measurement: Equatable, Sendable {
        public let name: String
        public let hours: Int
        public let rhMean: Double
        public let rhSpan: Double
        public let tempMean: Double
        /// Equilibrium humidity of the salt at the mean temperature.
        public let reference: Double
    }

    public enum Outcome: Equatable, Sendable {
        case measured(Measurement, CalibrationReply.Proposal?)
        case skipped(name: String, hours: Int)
        case unstable(name: String, span: Double)
    }

    public let outcome: Outcome

    /// The proposal of a measured reply, or `nil`.
    public var proposal: CalibrationReply.Proposal? {
        if case let .measured(_, proposal) = outcome { return proposal }
        return nil
    }

    /// Parses the lines of a `SALT` frame (a `BEGIN` line is allowed). The first line of the frame decides the outcome.
    /// Only a proposal key that `ConfigSchema.validate` accepts with its value is kept.
    public static func parse(lines: [String]) throws -> SaltReply {
        let body = lines.filter { !$0.hasPrefix("BEGIN ") }
        guard let first = body.first else { throw ParseError.missingLine("SALT") }
        let words = first.split(separator: " ")
        if first.hasPrefix("SKIP ") {
            guard words.count == 3, let h = hours(fields(first)["hours"]) else { throw ParseError.badLine(first) }
            return SaltReply(outcome: .skipped(name: String(words[1]), hours: h))
        }
        if first.hasPrefix("UNSTABLE ") {
            guard words.count == 3, let span = decimal(fields(first)["span"]) else { throw ParseError.badLine(first) }
            return SaltReply(outcome: .unstable(name: String(words[1]), span: span))
        }
        guard first.hasPrefix("SALT ") else { throw ParseError.missingLine("SALT") }
        let f = fields(first)
        guard words.count == 7, let h = hours(f["hours"]), let mean = decimal(f["rh_mean"]),
              let span = decimal(f["rh_span"]), let temp = decimal(f["temp_mean"]), let ref = decimal(f["reference"])
        else { throw ParseError.badLine(first) }
        var proposal: CalibrationReply.Proposal?
        for line in body.dropFirst() {
            guard let eq = line.firstIndex(of: "="), !line.contains(" ") else { continue }
            let key = String(line[..<eq]), value = String(line[line.index(after: eq)...])
            if key == expectedKey(sensor: String(words[1])), ConfigSchema.validate(key: key, value: value) == nil {
                proposal = CalibrationReply.Proposal(key: key, value: value)
            }
        }
        let measurement = Measurement(name: String(words[1]), hours: h, rhMean: mean, rhSpan: span, tempMean: temp,
                                      reference: ref)
        return SaltReply(outcome: .measured(measurement, proposal))
    }

    /// The key of the humidity offset of a sensor name: `rh_offset_pct` for `onboard`, else `<name>_rh_offset_pct`.
    private static func expectedKey(sensor: String) -> String {
        sensor == "onboard" ? "rh_offset_pct" : "\(sensor)_rh_offset_pct"
    }

    /// Config changes for the proposal against the active values (`current`); `nil` without a `CONFIG` reply
    /// makes the proposal a change. A proposal that equals the active value gives no change.
    public func changes(selected: Bool, current: [String: String]?) -> [ConfigChange] {
        guard selected, let proposal else { return [] }
        guard let current else { return [ConfigChange(key: proposal.key, old: "", new: proposal.value)] }
        var merged = current
        merged[proposal.key] = proposal.value
        return ConfigSchema.diff(old: current, new: merged)
    }

    private static func fields(_ line: String) -> [String: String] { CalibrationReply.fields(line) }
    private static func hours(_ s: String?) -> Int? { CalibrationReply.hours(s) }
    private static func decimal(_ s: String?) -> Double? { CalibrationReply.decimal(s) }
}

/// Reply of `BATTERY CAL <mV>`: the cell voltage that the panel measured, the value that the user measured and the
/// proposed `battery_offset_mv`.
public struct BatteryCalReply: Equatable, Sendable {
    /// The config key of the proposal.
    public static let key = "battery_offset_mv"
    /// Range of the argument of `BATTERY CAL` in mV (the firmware answers `ERR BAD_ARG` outside it).
    public static let millivoltRange = 2500...4400

    /// The voltage that the user measured with a multimeter.
    public let measured: Int
    /// The voltage that the panel reads with its active offset.
    public let panel: Int
    /// The active `battery_offset_mv`.
    public let offset: Int
    /// The `battery_offset_mv=<N>` line; only a value that `ConfigSchema.validate` accepts.
    public let proposal: CalibrationReply.Proposal

    /// Parses the lines of a `BATTERY CAL` frame (a `BEGIN` line is allowed, the `CRC32` line is checked by
    /// `ReplyAssembler`). A bad number gives `ParseError.badLine`, a missing or invalid proposal line `ParseError.missingLine`.
    public static func parse(lines: [String]) throws -> BatteryCalReply {
        let body = lines.filter { !$0.hasPrefix("BEGIN ") }
        guard let first = body.first, first.hasPrefix("BATTERY CAL ") else { throw ParseError.missingLine("BATTERY CAL") }
        let words = first.split(separator: " ")
        let f = CalibrationReply.fields(first)
        guard words.count == 5, Set(f.keys) == ["measured", "panel", "offset"],
              let measured = CalibrationReply.hours(f["measured"]), let panel = CalibrationReply.hours(f["panel"]),
              let offset = signed(f["offset"]), Self.millivoltRange.contains(measured)
        else { throw ParseError.badLine(first) }
        var proposal: CalibrationReply.Proposal?
        for line in body.dropFirst() {
            guard let eq = line.firstIndex(of: "="), !line.contains(" ") else { continue }
            let key = String(line[..<eq]), value = String(line[line.index(after: eq)...])
            if key == Self.key {
                // A leading zero, a plus sign or a repeated line is no proposal that the firmware wrote.
                guard proposal == nil, signed(value).map({ String($0) }) == value,
                      ConfigSchema.validate(key: key, value: value) == nil else { throw ParseError.badLine(line) }
                proposal = CalibrationReply.Proposal(key: key, value: value)
            }
        }
        guard let proposal else { throw ParseError.missingLine("battery_offset_mv") }
        return BatteryCalReply(measured: measured, panel: panel, offset: offset, proposal: proposal)
    }

    /// The mV of a typed text, or `nil` for text that is no whole number in `millivoltRange`.
    public static func parseMillivolts(_ text: String) -> Int? {
        let t = text.trimmingCharacters(in: .whitespaces)
        guard t.count <= 4, let mv = CalibrationReply.hours(t), millivoltRange.contains(mv) else { return nil }
        return mv
    }

    /// Message of an error status line of `BATTERY CAL`.
    public static func errorMessage(_ text: String) -> String {
        if text.hasPrefix("ERR NO_BATTERY") { return "No battery cell found" }
        if text.hasPrefix("ERR BAD_ARG") { return "Voltage outside 2500 to 4400 mV" }
        return "Battery calibration failed: \(text)"
    }

    /// Whole number with an optional minus sign.
    private static func signed(_ s: String?) -> Int? {
        guard let s, !s.isEmpty else { return nil }
        if s.hasPrefix("-") { return CalibrationReply.hours(String(s.dropFirst())).map { -$0 } }
        return CalibrationReply.hours(s)
    }

    /// Config change of the proposal against the active values (`current`); `nil` without a `CONFIG` reply makes the
    /// proposal a change. A proposal that equals the active value gives no change.
    public func changes(current: [String: String]?) -> [ConfigChange] {
        guard let current else { return [ConfigChange(key: proposal.key, old: "", new: proposal.value)] }
        var merged = current
        merged[proposal.key] = proposal.value
        return ConfigSchema.diff(old: current, new: merged)
    }
}

/// Reply of `FRSI R W`: the temperature factor of a wall from the last 6 hourly samples of a room sensor,
/// a wall slot and the outdoor slot.
public struct FrsiReply: Equatable, Sendable {
    public struct Measurement: Equatable, Sendable {
        public let room: String
        public let wall: String
        public let hours: Int
        public let frsi: Double
        public let span: Double
        /// Mean temperature difference of room and outdoor in C.
        public let deltaC: Double
    }

    public enum Outcome: Equatable, Sendable {
        case measured(Measurement, CalibrationReply.Proposal?)
        case skipped(hours: Int)
        /// `span` is `nil` for `span=--` (an hour without a usable factor).
        case unstable(span: Double?)
        case lowDelta
        case noOutdoor
    }

    public let outcome: Outcome

    /// The proposal of a measured reply, or `nil`.
    public var proposal: CalibrationReply.Proposal? {
        if case let .measured(_, proposal) = outcome { return proposal }
        return nil
    }

    /// Parses the lines of an `FRSI` frame (a `BEGIN` line is allowed) or the one line `ERR LOW_DELTA` or
    /// `ERR NO_OUTDOOR`. The first line decides the outcome. Only the key `wall_frsi_pct` is kept, and only with a
    /// value that `ConfigSchema.validate` accepts.
    public static func parse(lines: [String]) throws -> FrsiReply {
        let body = lines.filter { !$0.hasPrefix("BEGIN ") }
        guard let first = body.first else { throw ParseError.missingLine("FRSI") }
        if first == "ERR LOW_DELTA" { return FrsiReply(outcome: .lowDelta) }
        if first == "ERR NO_OUTDOOR" { return FrsiReply(outcome: .noOutdoor) }
        let words = first.split(separator: " ")
        let f = CalibrationReply.fields(first)
        if first.hasPrefix("SKIP ") {
            guard words.count == 2, let h = CalibrationReply.hours(f["hours"]) else { throw ParseError.badLine(first) }
            return FrsiReply(outcome: .skipped(hours: h))
        }
        if first.hasPrefix("UNSTABLE ") {
            guard words.count == 2, let text = f["span"] else { throw ParseError.badLine(first) }
            if text == "--" { return FrsiReply(outcome: .unstable(span: nil)) }
            guard let span = CalibrationReply.decimal(text) else { throw ParseError.badLine(first) }
            return FrsiReply(outcome: .unstable(span: span))
        }
        guard first.hasPrefix("FRSI ") else { throw ParseError.missingLine("FRSI") }
        guard words.count == 7, let room = f["room"], let wall = f["wall"], let h = CalibrationReply.hours(f["hours"]),
              let frsi = CalibrationReply.decimal(f["frsi"]), let span = CalibrationReply.decimal(f["span"]),
              let delta = CalibrationReply.decimal(f["delta_c"]) else { throw ParseError.badLine(first) }
        var proposal: CalibrationReply.Proposal?
        for line in body.dropFirst() {
            guard let eq = line.firstIndex(of: "="), !line.contains(" ") else { continue }
            let key = String(line[..<eq]), value = String(line[line.index(after: eq)...])
            if key == "wall_frsi_pct", ConfigSchema.validate(key: key, value: value) == nil {
                proposal = CalibrationReply.Proposal(key: key, value: value)
            }
        }
        let m = Measurement(room: room, wall: wall, hours: h, frsi: frsi, span: span, deltaC: delta)
        return FrsiReply(outcome: .measured(m, proposal))
    }

    /// Config changes for the proposal against the active values (`current`); `nil` without a `CONFIG` reply
    /// makes the proposal a change. A proposal that equals the active value gives no change.
    public func changes(current: [String: String]?) -> [ConfigChange] {
        guard let proposal else { return [] }
        guard let current else { return [ConfigChange(key: proposal.key, old: "", new: proposal.value)] }
        var merged = current
        merged[proposal.key] = proposal.value
        return ConfigSchema.diff(old: current, new: merged)
    }

    /// Result of a one-line reply (`.status`): `ERR LOW_DELTA` and `ERR NO_OUTDOOR` give a reply for the view and no
    /// message; any other line gives no reply and the message text (`errorText`).
    /// `hours` is the window of the request: `ERR BAD_ARG` of `FRSI R W <H>` (not 6 hours) means a firmware
    /// without the hour argument, because the app sends only valid sensors.
    public static func statusResult(_ text: String, hours: Int = ConsoleCommand.frsiDefaultHours) -> (reply: FrsiReply?, message: String?) {
        if let reply = try? parse(lines: [text]) { return (reply, nil) }
        if text == "ERR BAD_ARG", hours != ConsoleCommand.frsiDefaultHours { return (nil, ConsoleCommand.spreadFirmwareText) }
        return (nil, errorText(text))
    }

    /// Text of a `SKIP hours=<n>` reply: the samples the firmware has against the requested window.
    public static func skipText(hours: Int, requested: Int) -> String {
        "\(hours) of \(requested) h, too few samples (\(requested) needed)"
    }

    /// Text for the one-line error replies of `FRSI`; other text stays as it is.
    public static func errorText(_ reply: String) -> String {
        switch reply {
        case "ERR LOW_DELTA": return "Room and outdoor differ by less than 10 °C, measure on a colder day"
        case "ERR NO_OUTDOOR": return "No fresh outdoor reading: set outdoor_slot and wait for the outdoor sensor"
        case "ERR BAD_ARG": return "The two sensors must differ, the wall must be a slot and neither may be the outdoor slot"
        default: return reply
        }
    }
}

/// Two-point humidity calibration of one sensor: the `SALT` results of saturated sodium chloride and of saturated
/// magnesium chloride give a new gain and a new offset (`rh = raw * gain + offset`).
public enum TwoPointCalibration {
    public struct Result: Equatable, Sendable {
        public let gainKey: String
        public let offsetKey: String
        /// Gain with 3 decimals (steps of 0.002) and offset with 1 decimal, as `SET` values.
        public let gain: String
        public let offset: String
        /// Raw means (before the active gain and offset) at the NaCl and the MgCl2 point.
        public let rawNaCl: Double
        public let rawMgCl2: Double

        /// Config changes against the active values (`current`); a value that equals the active one gives no change.
        public func changes(current: [String: String]) -> [ConfigChange] {
            var merged = current
            merged[gainKey] = gain
            merged[offsetKey] = offset
            return ConfigSchema.diff(old: current, new: merged)
        }
    }

    public enum Failure: Error, Equatable, Sendable {
        case notMeasured
        case differentSensors
        case configUnknown
        case badActiveValues
        case pointsTooClose
        case clampedSample
        case gainOutOfRange(Double)
        case offsetOutOfRange(Double)

        public var text: String {
            switch self {
            case .notMeasured: return "Check both salts first"
            case .differentSensors: return "The two checks belong to different sensors"
            case .configUnknown: return "Read the config first: the active gain and offset are unknown"
            case .badActiveValues: return "The active gain or offset is not a valid number"
            case .pointsTooClose: return "The two raw means are too close or in the wrong order"
            case .clampedSample: return "A mean humidity at 0 or 100 %RH is clamped, so no raw value follows"
            case let .gainOutOfRange(g): return "Gain \(String(format: "%.3f", g)) is outside 0.90 to 1.10, no SET sent"
            case let .offsetOutOfRange(o): return "Offset \(String(format: "%.1f", o)) is outside -10.0 to 10.0, no SET sent"
            }
        }
    }

    /// Step of the stored gain.
    static let gainStep = 0.002

    /// The keys of a sensor name: `onboard` has `rh_gain` and `rh_offset_pct`, `slotN` has `slotN_rh_gain` and
    /// `slotN_rh_offset_pct`.
    public static func keys(sensor: String) -> (gain: String, offset: String) {
        sensor == "onboard" ? ("rh_gain", "rh_offset_pct") : ("\(sensor)_rh_gain", "\(sensor)_rh_offset_pct")
    }

    /// Calculates gain and offset from the two measured replies. The history samples already contain the active
    /// gain and offset, so the raw means are `(mean - offset) / gain`. The gain is the slope through the two
    /// references, rounded to 0.002; the offset is the mean residual at the two points.
    public static func compute(naCl: SaltReply?, mgCl2: SaltReply?, current: [String: String]?) throws -> Result {
        guard let naCl, let mgCl2, case let .measured(a, _) = naCl.outcome, case let .measured(b, _) = mgCl2.outcome
        else { throw Failure.notMeasured }
        guard a.name == b.name else { throw Failure.differentSensors }
        guard let current else { throw Failure.configUnknown }
        let k = keys(sensor: a.name)
        guard let activeGain = ConfigSchema.parseNumber(current[k.gain] ?? ConfigSchema.entry(for: k.gain)?.defaultValue ?? ""),
              let activeOffset = ConfigSchema.parseNumber(current[k.offset] ?? ConfigSchema.entry(for: k.offset)?.defaultValue ?? ""),
              activeGain > 0
        else { throw Failure.badActiveValues }
        guard (0.5...99.5).contains(a.rhMean), (0.5...99.5).contains(b.rhMean) else { throw Failure.clampedSample }
        let rawA = (a.rhMean - activeOffset) / activeGain
        let rawB = (b.rhMean - activeOffset) / activeGain
        guard rawA - rawB > 1.0 else { throw Failure.pointsTooClose } // NaCl is the wetter point
        let slope = (a.reference - b.reference) / (rawA - rawB)
        guard slope >= 0.9, slope <= 1.1 else { throw Failure.gainOutOfRange(slope) }
        let gain = (slope / gainStep).rounded() * gainStep
        let offset = (((a.reference - gain * rawA) + (b.reference - gain * rawB)) / 2 * 10).rounded() / 10
        let gainText = String(format: "%.3f", gain), offsetText = String(format: "%.1f", offset)
        if ConfigSchema.validate(key: k.gain, value: gainText) != nil { throw Failure.gainOutOfRange(gain) }
        if ConfigSchema.validate(key: k.offset, value: offsetText) != nil { throw Failure.offsetOutOfRange(offset) }
        return Result(gainKey: k.gain, offsetKey: k.offset, gain: gainText, offset: offsetText, rawNaCl: rawA, rawMgCl2: rawB)
    }
}

/// The sensors that the calibration pickers offer: the onboard sensor (0), the slots 1 to 5 and each slot 6 to 10
/// with a reading (`STATUS` state `OK`, `STALE` or `BATLOW`; `EMPTY` and `DISABLED` have none). Without a `STATUS` reply only 0 to 5 show.
public enum CalibrationSensors {
    public static let alwaysShown = 0...5
    public static let extraSlots = 6...10
    private static let readingStates: Set<String> = ["OK", "STALE", "BATLOW"]

    public static func selectable(status: [StatusSensor]?) -> [Int] {
        let extra = (status ?? []).filter { extraSlots.contains($0.index) && readingStates.contains($0.state) }.map(\.index)
        return Array(alwaysShown) + Array(Set(extra)).sorted()
    }
}

/// One sensor line of the `SPREAD` reply.
public struct SensorSpread: Equatable, Sendable {
    public let name: String
    /// Deviation of the temperature mean from the median in C.
    public let tempDev: Double
    /// Deviation of the humidity mean from the median in %RH.
    public let rhDev: Double
    public let isOutlier: Bool

    /// The slot number 1 to 10 of a name `slot<N>`; `nil` for `onboard` and for every other name.
    public var slot: Int? {
        guard name.hasPrefix("slot"), let n = CalibrationReply.hours(String(name.dropFirst(4))), (1...10).contains(n)
        else { return nil }
        return n
    }
}

/// The proposal line after an `OUTLIER` row of `SPREAD`: `<temp_key>=<x> <rh_key>=<x>`.
public struct SpreadProposal: Equatable, Sendable {
    /// The sensor name of the `OUTLIER` row (`onboard` or `slot<N>`).
    public let sensor: String
    public let tempKey: String
    public let tempValue: String
    public let rhKey: String
    public let rhValue: String

    public init(sensor: String, tempKey: String, tempValue: String, rhKey: String, rhValue: String) {
        self.sensor = sensor
        self.tempKey = tempKey
        self.tempValue = tempValue
        self.rhKey = rhKey
        self.rhValue = rhValue
    }
}

/// Reply of the console command `SPREAD`: the co-location check of all sensors.
public struct SpreadReply: Equatable, Sendable {
    public enum Outcome: Equatable, Sendable {
        case measured(sensors: Int, tempMedian: Double, rhMedian: Double, rows: [SensorSpread])
        /// Fewer than 3 sensors have 6 hourly samples.
        case skipped(sensors: Int)
        /// `SPREAD QUICK` with fewer than 12 samples (`SKIP samples=<n>`, n is the largest count of any sensor).
        case quickSkipped(samples: Int)
    }

    public let outcome: Outcome
    /// One proposal for each `OUTLIER` row, in reply order. Empty for a reply without proposal lines.
    public let proposals: [SpreadProposal]

    public init(outcome: Outcome, proposals: [SpreadProposal] = []) {
        self.outcome = outcome
        self.proposals = proposals
    }

    /// Config changes of the proposals of the selected sensors against the active values (`current`); a value
    /// that equals the active one gives no change. Without a `CONFIG` reply each selected value is a change.
    public func changes(selecting sensors: Set<String>, current: [String: String]?) -> [ConfigChange] {
        let chosen = proposals.filter { sensors.contains($0.sensor) }
        let pairs = chosen.flatMap { [($0.tempKey, $0.tempValue), ($0.rhKey, $0.rhValue)] }
        guard let current else { return pairs.map { ConfigChange(key: $0.0, old: "", new: $0.1) } }
        var merged = current
        for (k, v) in pairs { merged[k] = v }
        return ConfigSchema.diff(old: current, new: merged)
    }

    /// The sensors of a measured reply, else an empty list.
    public var rows: [SensorSpread] {
        if case let .measured(_, _, _, rows) = outcome { return rows }
        return []
    }

    /// Parses the lines of a `SPREAD` frame (a `BEGIN` line is allowed). The first line decides the outcome.
    /// Throws `ParseError.badLine` for a bad number, a count that differs from the `SENSOR` lines or a flag
    /// other than `OK` and `OUTLIER`.
    public static func parse(lines: [String]) throws -> SpreadReply {
        let body = lines.filter { !$0.hasPrefix("BEGIN ") }
        guard let first = body.first else { throw ParseError.missingLine("SPREAD") }
        let words = first.split(separator: " ")
        let f = CalibrationReply.fields(first)
        if first.hasPrefix("SKIP "), f["samples"] != nil {
            guard words.count == 2, let n = CalibrationReply.hours(f["samples"]), n < ConsoleCommand.spreadQuickSamples
            else { throw ParseError.badLine(first) }
            return SpreadReply(outcome: .quickSkipped(samples: n))
        }
        if first.hasPrefix("SKIP ") {
            guard words.count == 2, let n = CalibrationReply.hours(f["sensors"]) else { throw ParseError.badLine(first) }
            return SpreadReply(outcome: .skipped(sensors: n))
        }
        guard first.hasPrefix("SPREAD ") else { throw ParseError.missingLine("SPREAD") }
        guard words.count == 4, let n = CalibrationReply.hours(f["sensors"]),
              let temp = CalibrationReply.decimal(f["temp_median"]), let rh = CalibrationReply.decimal(f["rh_median"])
        else { throw ParseError.badLine(first) }
        var rows: [SensorSpread] = []
        var proposals: [SpreadProposal] = []
        for line in body.dropFirst() where !line.isEmpty && !line.hasPrefix("CRC32") {
            if !line.hasPrefix("SENSOR ") {
                guard let owner = rows.last, owner.isOutlier else { throw ParseError.badLine(line) }
                let pw = line.split(separator: " ")
                guard pw.count == 2, let t = proposalPair(pw[0], suffix: "temp_offset_c"),
                      let h = proposalPair(pw[1], suffix: "rh_offset_pct"),
                      t.prefix == h.prefix, t.prefix == (owner.name == "onboard" ? "" : owner.name + "_")
                else { throw ParseError.badLine(line) }
                proposals.append(SpreadProposal(sensor: owner.name, tempKey: t.key, tempValue: t.value,
                                                rhKey: h.key, rhValue: h.value))
                continue
            }
            let w = line.split(separator: " ")
            let lf = CalibrationReply.fields(line)
            guard w.count == 5, let t = CalibrationReply.decimal(lf["temp_dev"]),
                  let h = CalibrationReply.decimal(lf["rh_dev"]), w[4] == "OK" || w[4] == "OUTLIER"
            else { throw ParseError.badLine(line) }
            rows.append(SensorSpread(name: String(w[1]), tempDev: t, rhDev: h, isOutlier: w[4] == "OUTLIER"))
        }
        guard rows.count == n else { throw ParseError.badLine(first) }
        return SpreadReply(outcome: .measured(sensors: n, tempMedian: temp, rhMedian: rh, rows: rows),
                           proposals: proposals)
    }

    /// Splits `<prefix><suffix>=<number>`; `nil` for another suffix or a bad number.
    private static func proposalPair(_ word: Substring, suffix: String)
        -> (key: String, prefix: String, value: String)? {
        let parts = word.split(separator: "=", omittingEmptySubsequences: false)
        guard parts.count == 2, parts[0].hasSuffix(suffix), CalibrationReply.decimal(String(parts[1])) != nil
        else { return nil }
        return (String(parts[0]), String(parts[0].dropLast(suffix.count)), String(parts[1]))
    }
}

/// One row of the `CALIB AGE` reply: when the user last set an offset or gain key of one sensor.
public struct CalibrationAgeRow: Equatable, Identifiable, Sendable {
    public var id: Int { sensor }
    /// 0 onboard, 1 to 10 a slot.
    public let sensor: Int
    /// Configured sensor name, empty for none.
    public let name: String
    /// `YYYY-MM-DD` of the last successful `SET`; `nil` for an unknown date.
    public let date: String?
    /// Whole days since `date`; `nil` for an unknown date and when the panel clock is not trusted.
    public let days: Int?

    /// Days above this count raise the warning.
    public static let warnAboveDays = 365

    /// True above the default limit of `warnAboveDays`.
    public var isOld: Bool { isOld(limitDays: Self.warnAboveDays) }

    /// True above `limitDays` days; a limit of 0 is off and never warns (`calib_max_age_d`, see `ConfigReply.calibMaxAgeDays`).
    public func isOld(limitDays: Int) -> Bool { limitDays > 0 && (days ?? 0) > limitDays }

    /// `Calibrated <N> days ago`, `Calibration date unknown` without a date, `Calibrated on <date>` without a day count.
    public var text: String {
        guard let date else { return "Calibration date unknown" }
        guard let days else { return "Calibrated on \(date)" }
        switch days {
        case 0: return "Calibrated today"
        case 1: return "Calibrated 1 day ago"
        default: return "Calibrated \(days) days ago"
        }
    }
}

/// Parsed `CALIB AGE` reply: one row for each sensor 0 to 10 (NVS and RTC clock only, USB and BLE).
public struct CalibrationAgeReply: Equatable, Sendable {
    public static let header = "sensor,name,date,days"
    public static let sensorCount = 11

    public let rows: [CalibrationAgeRow]

    /// `lines` hold `BEGIN CALIB AGE`, the header and the rows (without the `CRC32` line).
    /// Throws `badLine` for a wrong column count, a sensor that is not the next number from 0, a date that is not a real
    /// `YYYY-MM-DD` date, a day count without a date, with a sign, a leading zero or more than 6 digits, and `missingLine` for a missing head.
    public static func parse(lines: [String]) throws -> CalibrationAgeReply {
        guard lines.first == "BEGIN CALIB AGE" else { throw ParseError.missingLine("BEGIN CALIB AGE") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        var rows: [CalibrationAgeRow] = []
        for line in lines.dropFirst(2) {
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == 4, let sensor = strictInt(c[0]), sensor == rows.count, sensor < sensorCount else {
                throw ParseError.badLine(line)
            }
            var date: String?
            var days: Int?
            if !c[2].isEmpty {
                guard isDate(c[2]) else { throw ParseError.badLine(line) }
                date = c[2]
            }
            if !c[3].isEmpty {
                guard date != nil, c[3].utf8.count <= 6, let d = strictInt(c[3]) else { throw ParseError.badLine(line) }
                days = d
            }
            rows.append(CalibrationAgeRow(sensor: sensor, name: c[1], date: date, days: days))
        }
        guard rows.count == sensorCount else { throw ParseError.badLine(lines.last ?? header) }
        return CalibrationAgeReply(rows: rows)
    }

    /// Plain decimal digits without sign or leading zero, like the firmware prints them.
    private static func strictInt(_ s: String) -> Int? {
        guard !s.isEmpty, s.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }), s == "0" || !s.hasPrefix("0") else { return nil }
        return Int(s)
    }

    private static func isDate(_ s: String) -> Bool {
        let p = s.split(separator: "-", omittingEmptySubsequences: false).map(String.init)
        guard p.count == 3, p[0].utf8.count == 4, p[1].utf8.count == 2, p[2].utf8.count == 2,
              p.allSatisfy({ $0.utf8.allSatisfy { $0 >= 0x30 && $0 <= 0x39 } }),
              let y = Int(p[0]), let m = Int(p[1]), let d = Int(p[2]), (1...12).contains(m), d >= 1 else { return false }
        let leap = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
        let length = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][m - 1]
        return d <= length
    }
}

/// Decides which sensors get a calibration age notice. A sensor needs a reading (state `OK`, `STALE` or `BATLOW`)
/// and an age above the limit (`calib_max_age_d`, default `CalibrationAgeRow.warnAboveDays`, 0 is off). After a notice the sensor stays quiet for `repeatDays`.
/// The last notice date of each sensor lives in a key-value store (`UserDefaults` in the app).
public final class CalibrationAgeWatch {
    public static let repeatDays = 30
    public static let keyPrefix = "calibrationAgeNotice."
    private static let readingStates: Set<String> = ["OK", "STALE", "BATLOW"]

    private let store: PinStore
    private let clock: () -> Date

    public init(store: PinStore, clock: @escaping () -> Date = Date.init) {
        self.store = store
        self.clock = clock
    }

    /// The sensors (0 to 10, ascending) that need a notice now; each one is stored as noticed.
    /// Without a `status` no sensor has a known reading, so the result is empty.
    /// `limitDays` is `calib_max_age_d` (`ConfigReply.calibMaxAgeDays`); 0 gives no notice.
    public func due(reply: CalibrationAgeReply, status: [StatusSensor]?, limitDays: Int = CalibrationAgeRow.warnAboveDays) -> [Int] {
        guard let status else { return [] }
        let now = clock().timeIntervalSince1970
        var result: [Int] = []
        for row in reply.rows where row.isOld(limitDays: limitDays) {
            guard status.contains(where: { $0.index == row.sensor && Self.readingStates.contains($0.state) }) else { continue }
            let key = Self.keyPrefix + String(row.sensor)
            if let text = store.string(forKey: key), let last = TimeInterval(text),
               now - last < Double(Self.repeatDays) * 86_400, now >= last { continue }
            store.set(String(Int(now)), forKey: key)
            result.append(row.sensor)
        }
        return result
    }

    /// Text of the notification for one sensor.
    public static func notificationBody(sensor: Int, days: Int, config: ConfigReply?) -> String {
        "Calibration is \(days) days old: \(EventText.roomName(tile: sensor, config: config)). Open the calibration."
    }
}
