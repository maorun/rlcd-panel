import Foundation

/// One row of the `HELP` reply: the transport rules of one command word.
public struct HelpRow: Equatable {
    public let word: String
    public let usb: Bool
    /// 0 not over BLE, 1 at each `ble_console` level, 2 only with `ble_console` 2.
    public let ble: Int
    public let write: Bool
    public let card: Bool
}

/// Verdict of `HelpReply.availability` for one command on one link.
public enum CommandAvailability: Equatable {
    case available
    case unavailable(reason: String)

    public var isAvailable: Bool { self == .available }
    public var reason: String? {
        if case let .unavailable(reason) = self { return reason }
        return nil
    }
}

/// Parsed `HELP` reply (`SerialConsoleRunner::showHelp` of the firmware).
public struct HelpReply: Equatable {
    public static let header = "command,usb,ble,write,card"
    public let rows: [HelpRow]

    /// `lines` hold `BEGIN HELP`, the header and the rows, without the `CRC32` line.
    public static func parse(lines: [String]) throws -> HelpReply {
        guard lines.first == "BEGIN HELP" else { throw ParseError.missingLine("BEGIN HELP") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        var rows: [HelpRow] = []
        var seen = Set<String>()
        for line in lines.dropFirst(2) {
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == 5, !c[0].isEmpty, let usb = flag(c[1]), let ble = Int(c[2]), (0...2).contains(ble),
                  let write = flag(c[3]), let card = flag(c[4]), seen.insert(c[0]).inserted else {
                throw ParseError.badLine(line)
            }
            rows.append(HelpRow(word: c[0], usb: usb, ble: ble, write: write, card: card))
        }
        return HelpReply(rows: rows)
    }

    private static func flag(_ s: String) -> Bool? {
        s == "1" ? true : s == "0" ? false : nil
    }

    /// The row of a command line: the longest command word that the line starts with, on a word boundary
    /// (`SET BEGIN` beats `SET`, `CONFIG CHANGED` falls back to `CONFIG`). `nil` for an unknown word.
    public func row(forCommand line: String) -> HelpRow? {
        let upper = line.uppercased()
        return rows.filter { upper == $0.word || upper.hasPrefix($0.word + " ") }
            .max { $0.word.count < $1.word.count }
    }

    /// Whether the active link accepts the command. An unknown word stays available, so a newer or older
    /// firmware never locks a button. `bleConsoleLevel` is the `ble_console` value of the last `CONFIG` reply.
    public func availability(of line: String, onUsb: Bool, bleConsoleLevel: Int) -> CommandAvailability {
        guard let row = row(forCommand: line) else { return .available }
        if onUsb { return row.usb ? .available : .unavailable(reason: "Not over USB") }
        switch row.ble {
        case 0: return .unavailable(reason: "USB only")
        case 2 where bleConsoleLevel < 2: return .unavailable(reason: "Needs ble_console=2")
        default: return .available
        }
    }

    /// The same check without a `HELP` reply: each command stays available.
    public static func availability(_ help: HelpReply?, of line: String, onUsb: Bool, bleConsoleLevel: Int) -> CommandAvailability {
        help?.availability(of: line, onUsb: onUsb, bleConsoleLevel: bleConsoleLevel) ?? .available
    }
}
