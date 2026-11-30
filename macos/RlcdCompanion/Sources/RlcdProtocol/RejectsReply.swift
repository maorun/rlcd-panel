import Foundation

/// Why the firmware rejected a packet (`RejectReason` text of the `REJECTS` reply).
public enum RejectReason: String, Equatable, CaseIterable {
    case full = "FULL"
    case unassigned = "UNASSIGNED"
    case disabled = "DISABLED"
    case jump = "JUMP"
    case weak = "WEAK"
}

public struct RejectRow: Equatable, Identifiable {
    public var id: String { mac }
    public let mac: String
    public let format: String
    public let reason: RejectReason
    /// Rejected packets of the MAC in the last scan, 1 to 255.
    public let count: Int
    /// Strongest RSSI of the MAC in dBm (-128 to -1), `nil` for the old header and for the firmware value 0 (no value).
    public let rssi: Int?
}

/// Parsed `REJECTS` reply.
public struct RejectsReply: Equatable {
    public static let header = "mac,format,reason,count"
    /// Header of the reply with the strongest RSSI of each MAC.
    public static let headerRssi = "mac,format,reason,count,rssi"

    /// What the user does to get a sensor accepted for the given reject reason.
    public static func advice(_ reason: RejectReason) -> String {
        switch reason {
        case .full: "Free a slot"
        case .unassigned: "Set a fixed MAC or slot_auto_assign=1"
        case .disabled: "Set slot<N>_enabled=1"
        case .jump: "Check jump_limit_c and jump_limit_rh"
        case .weak: "Move the sensor or lower auto_assign_min_rssi"
        }
    }

    /// Text of the `DROPPED,<N>` row, `nil` without lost MACs.
    public static func droppedText(_ count: Int) -> String? {
        count > 0 ? "\(count) more \(count == 1 ? "sensor" : "sensors") not listed" : nil
    }

    public let rows: [RejectRow]
    /// MACs that the firmware dropped (`DROPPED,<N>` row), 0 without that row.
    public let dropped: Int

    /// Text of the RSSI of a row, `-58 dBm`, `nil` without a value.
    public static func rssiText(_ rssi: Int?) -> String? { rssi.map { "\($0) dBm" } }

    /// `lines` hold `BEGIN REJECTS`, the header and the rows.
    public static func parse(lines: [String]) throws -> RejectsReply {
        guard lines.first == "BEGIN REJECTS" else { throw ParseError.missingLine("BEGIN REJECTS") }
        guard lines.count >= 2, lines[1] == header || lines[1] == headerRssi else { throw ParseError.missingLine(header) }
        let columns = lines[1] == headerRssi ? 5 : 4
        var rows: [RejectRow] = []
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
            guard c.count == columns, SlotAssignment.isValidMac(c[0]), ScanReply.formats.contains(c[1]),
                  let reason = RejectReason(rawValue: c[2]), let count = plainInt(c[3]), (1...255).contains(count) else {
                throw ParseError.badLine(line)
            }
            guard seen.insert(c[0].uppercased()).inserted else { throw ParseError.badLine(line) } // one row per MAC
            var rssi: Int?
            if columns == 5 {
                guard let value = plainInt(c[4]), (-128...0).contains(value) else { throw ParseError.badLine(line) }
                rssi = value == 0 ? nil : value
            }
            rows.append(RejectRow(mac: c[0].uppercased(), format: c[1], reason: reason, count: count, rssi: rssi))
        }
        return RejectsReply(rows: rows, dropped: dropped)
    }
}
