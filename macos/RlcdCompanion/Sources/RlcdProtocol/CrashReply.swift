import Foundation

/// The crash summary of the last core dump: the task, the program counter, the exception cause and the backtrace.
public struct CrashRecord: Equatable, Sendable {
    public let task: String
    public let pc: UInt32
    public let cause: UInt32
    public let backtrace: [UInt32]

    public init(task: String, pc: UInt32, cause: UInt32, backtrace: [UInt32]) {
        self.task = task
        self.pc = pc
        self.cause = cause
        self.backtrace = backtrace
    }

    /// `<task> pc 400d1234 cause 29`
    public var summary: String { "\(task) pc \(CrashReply.hex(pc)) cause \(cause)" }

    /// The backtrace addresses, comma separated; `--` for an empty backtrace.
    public var backtraceText: String {
        backtrace.isEmpty ? "--" : backtrace.map(CrashReply.hex).joined(separator: ", ")
    }
}

/// Reply of the console command `CRASH` (`SerialConsoleRunner::showCrash`):
/// `CRASH task=<name> pc=<8 hex> cause=<N> bt=<8 hex, ...>` or `CRASH NONE`, then the `CRC32` line.
/// `CRASH CLEAR` answers `OK CRASH CLEAR` or `ERR ...`.
public enum CrashReply: Equatable, Sendable {
    /// `CRASH NONE`: the panel holds no core dump.
    case noCrash
    case found(CrashRecord)

    public static let maxBacktrace = 16
    public static let readOnlyText = "Set ble_console=2 to apply"

    public static func hex(_ value: UInt32) -> String {
        let text = String(value, radix: 16)
        return String(repeating: "0", count: max(0, 8 - text.count)) + text
    }

    private static func isHex8(_ text: Substring) -> Bool {
        text.utf8.count == 8 && text.utf8.allSatisfy { ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) }
    }

    private static func hex8(_ text: Substring, line: String) throws -> UInt32 {
        guard isHex8(text), let v = UInt32(text, radix: 16) else { throw ParseError.badLine(line) }
        return v
    }

    /// `lines` hold the verified frame lines. A missing `CRASH` line throws `ParseError.missingLine`.
    /// An extra line, a bad field, a hex value that is not 8 lower-case digits, a cause above 4294967295
    /// and a backtrace above 16 values throw `ParseError.badLine`.
    public static func parse(lines: [String]) throws -> CrashReply {
        let body = lines.filter { !$0.hasPrefix("CRC32") }
        guard let line = body.first(where: { $0 == "CRASH" || $0.hasPrefix("CRASH ") }) else { throw ParseError.missingLine("CRASH") }
        guard body.count == 1 else { throw ParseError.badLine(line) }
        if line == "CRASH NONE" { return .noCrash }
        let tokens = line.split(separator: " ", omittingEmptySubsequences: false)
        guard tokens.count == 5, tokens[0] == "CRASH" else { throw ParseError.badLine(line) }
        func value(_ index: Int, _ key: String) throws -> Substring {
            guard tokens[index].hasPrefix(key + "=") else { throw ParseError.badLine(line) }
            return tokens[index].dropFirst(key.count + 1)
        }
        let task = try value(1, "task")
        guard !task.isEmpty else { throw ParseError.badLine(line) }
        let pc = try hex8(try value(2, "pc"), line: line)
        let causeText = try value(3, "cause")
        guard !causeText.isEmpty, causeText.count <= 10, causeText.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }),
              let cause = UInt32(causeText) else { throw ParseError.badLine(line) }
        let bt = try value(4, "bt")
        var backtrace: [UInt32] = []
        if !bt.isEmpty {
            for part in bt.split(separator: ",", omittingEmptySubsequences: false) { backtrace.append(try hex8(part, line: line)) }
        }
        guard backtrace.count <= maxBacktrace else { throw ParseError.badLine(line) }
        return .found(CrashRecord(task: String(task), pc: pc, cause: cause, backtrace: backtrace))
    }

    /// Text for an `ERR` reply of `CRASH`; unknown text stays as it is.
    public static func errorMessage(_ reply: String) -> String {
        switch reply {
        case "ERR READ_FAILED": return "The crash record is unreadable (corrupt)"
        case "ERR READ_ONLY": return readOnlyText
        case "ERR BAD_ARG": return "The panel rejected the command"
        default: return reply
        }
    }

    /// Text for the replies of `CRASH CLEAR`; unknown text stays as it is.
    public static func clearMessage(_ reply: String) -> String {
        switch reply {
        case "OK CRASH CLEAR": return "Crash record cleared"
        case "ERR ERASE_FAILED": return "The panel could not erase the crash record"
        case "ERR READ_ONLY": return readOnlyText
        case "ERR BAD_ARG": return "The panel rejected the command"
        default: return reply
        }
    }

    /// Lines for the diagnostics report: `Crash: none`, or the summary and the backtrace.
    public var reportLines: [String] {
        switch self {
        case .noCrash: return ["Crash: none"]
        case let .found(r): return ["Crash: \(r.summary)", "Backtrace: \(r.backtraceText)"]
        }
    }
}
