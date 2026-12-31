import Foundation

/// One text report of `VERSION`, `STATUS`, `CONFIG`, `EVENTS` and `REJECTS` for a fault report.
/// A section `SELFTEST` holds the last self-test result when the user ran one.
public enum DiagnosticsReport {
    public enum Link: String, Equatable, Sendable { case usb = "USB", ble = "BLE" }

    public struct Failure: Error, Equatable, Sendable {
        public let reason: String
        public init(reason: String) { self.reason = reason }
    }

    /// The reply of one command: its verified lines, or the reason of a failed reply.
    public struct Section: Equatable, Sendable {
        public let command: String
        public let result: Result<[String], Failure>
        public init(command: String, result: Result<[String], Failure>) {
            self.command = command
            self.result = result
        }
    }

    public static let commands: [ConsoleCommand] = [.version, .status, .config, .events, .rejects]
    public static let hiddenValue = "<hidden>"

    /// Joins the sections in the given order. Removes each `CRC32` line. Replaces the value of each name
    /// and MAC key of `ConfigSchema` with `<hidden>`, unless `includeNames` is true.
    /// `reception` adds a `## RECEPTION` section after all other sections. A nil value leaves it out.
    /// Names show as `<hidden>` unless `includeNames` is true. The data is the last read; the report sends no command.
    /// `calibrationAge` adds a `## Calibration age` section after the reception section. A nil value leaves it out.
    /// `crash` adds a `## CRASH` section after the calibration age section. A nil value leaves it out.
    public static func build(appVersion: String, link: Link, includeNames: Bool, sections: [Section], reception: ReceptionReply? = nil, calibrationAge: CalibrationAgeReply? = nil, crash: CrashReply? = nil) -> String {
        var out = ["RLCD Companion \(appVersion)", "Link: \(link.rawValue)"]
        for s in sections {
            out.append("")
            out.append("## \(s.command)")
            switch s.result {
            case let .failure(f):
                out.append("ERROR \(f.reason)")
            case let .success(lines):
                for line in lines where !line.hasPrefix("CRC32") {
                    if includeNames { out.append(line) }
                    else if s.command == ConsoleCommand.rejects.line { out.append(redactReject(line)) }
                    else { out.append(redact(line)) }
                    // A malformed WAKE line stays in the report as raw text; only the summary line is skipped.
                    if s.command == ConsoleCommand.selfTest.line, line.hasPrefix("END SELFTEST"), let r = try? SelfTestReply.parse(lines: lines) {
                        out.append("Self-test: " + (r.passed ? "passed" : "FAILED") + ", \(r.pass) ok, \(r.fail) failed")
                    }
                    if s.command == ConsoleCommand.status.line, let m = try? WakeMetrics.parse(line: line), line.hasPrefix("WAKE ") {
                        out.append("Wake cycle: \(m.cause), boots \(m.boots), battery interval \(m.batteryIntervalS) s")
                    }
                    if s.command == ConsoleCommand.status.line, line.hasPrefix("LATCH "), let m = try? LatchMetrics.parse(line: line) {
                        out.append(badgeSummary(m))
                    }
                    if s.command == ConsoleCommand.status.line, line.hasPrefix("NOISE "), let m = try? NoiseMetrics.parse(line: line) {
                        out.append("Noise: \(m.levelText), \(m.peakText)")
                    }
                    if s.command == ConsoleCommand.status.line, line.hasPrefix("QUIET "), let m = try? QuietMetrics.parse(line: line) {
                        out.append("Quiet hours: \(m.windowText), \(m.reportActiveText)")
                    }
                }
            }
        }
        if let reception {
            out.append("")
            out.append("## RECEPTION")
            out.append(contentsOf: receptionLines(reception, includeNames: includeNames))
        }
        if let calibrationAge {
            out.append("")
            out.append("## Calibration age")
            out.append(contentsOf: calibrationAgeLines(calibrationAge, includeNames: includeNames))
        }
        if let crash {
            out.append("")
            out.append("## CRASH")
            out.append(contentsOf: crash.reportLines)
        }
        return out.joined(separator: "\n") + "\n"
    }

    /// `<name>: <date> (<N> days)` or `<name>: not calibrated`. An unnamed sensor shows `Sensor <N>`;
    /// a name shows as `<hidden>` unless `includeNames`. A date without a day count (untrusted clock) shows the date only.
    private static func calibrationAgeLines(_ r: CalibrationAgeReply, includeNames: Bool) -> [String] {
        r.rows.map { row in
            let name = row.name.isEmpty ? "Sensor \(row.sensor)" : (includeNames ? row.name : hiddenValue)
            guard let date = row.date else { return "\(name): not calibrated" }
            guard let days = row.days else { return "\(name): \(date)" }
            return "\(name): \(date) (\(days) days)"
        }
    }

    /// `slot <N> <name> <received>/<scans>`. An unnamed slot shows `--`; a name shows as `<hidden>` unless `includeNames`.
    private static func receptionLines(_ r: ReceptionReply, includeNames: Bool) -> [String] {
        r.rows.map { row in
            let name = row.name.isEmpty ? "--" : (includeNames ? row.name : hiddenValue)
            return "slot \(row.slot) \(name) \(row.received)/\(row.scans)"
        }
    }

    /// `Panel badges: 1 V; 10 D, BAT LOW` (sensor number, then its badges) or `Panel badges: none`.
    private static func badgeSummary(_ m: LatchMetrics) -> String {
        let parts = (0..<LatchMetrics.sensorCount).compactMap { i -> String? in
            let b = m.badges(forSensor: i)
            return b.isEmpty ? nil : "\(i) " + b.joined(separator: ", ")
        }
        return "Panel badges: " + (parts.isEmpty ? "none" : parts.joined(separator: "; "))
    }

    /// `REJECTS` rows are `<MAC>,<format>,<reason>,<count>`. The first field is a foreign MAC.
    /// The header, the `DROPPED,<N>` row and lines without a comma stay as they are.
    private static func redactReject(_ line: String) -> String {
        if line.hasPrefix("mac,") || line.hasPrefix("DROPPED,") { return line }
        guard let comma = line.firstIndex(of: ",") else { return line }
        return hiddenValue + line[comma...]
    }

    private static func redact(_ line: String) -> String {
        if line.hasPrefix("SENSOR ") { return redactSensor(line) }
        if line.hasPrefix("BLE ") { return redactBle(line) }
        guard let eq = line.firstIndex(of: "=") else { return line }
        let key = String(line[..<eq])
        guard let kind = ConfigSchema.entry(for: key)?.kind, kind == .name || kind == .mac else { return line }
        return key + "=" + hiddenValue
    }

    /// `SENSOR <i> <name> temp=...`: the name has 1 to 12 characters and may hold spaces.
    private static func redactSensor(_ line: String) -> String {
        let parts = line.split(separator: " ", maxSplits: 2, omittingEmptySubsequences: false)
        guard parts.count == 3, let end = parts[2].range(of: " temp=") else {
            // An unknown shape must not leak the name: keep only the word and the index.
            return parts.count >= 2 ? "\(parts[0]) \(parts[1]) \(hiddenValue)" : line
        }
        let rest = parts[2][end.lowerBound...].split(separator: " ", omittingEmptySubsequences: true).map { part -> String in
            part.hasPrefix("mac=") && part != "mac=--" ? "mac=" + hiddenValue : String(part)
        }.joined(separator: " ")
        return "\(parts[0]) \(parts[1]) \(hiddenValue) " + rest
    }

    /// `BLE rejected=.. last=<MAC|--> ...`: the MAC belongs to a foreign device.
    private static func redactBle(_ line: String) -> String {
        line.split(separator: " ", omittingEmptySubsequences: false).map { part -> String in
            part.hasPrefix("last=") && part != "last=--" ? "last=" + hiddenValue : String(part)
        }.joined(separator: " ")
    }
}
