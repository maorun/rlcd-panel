import Foundation

/// One row of the `RECEPTION` reply: the scan pattern of one registry slot.
public struct ReceptionRow: Equatable, Identifiable {
    public var id: Int { slot }
    /// Registry slot, 1 to 10.
    public let slot: Int
    public let mac: String
    /// Name bound to the MAC, empty for an unknown MAC.
    public let name: String
    /// Counted scans, 0 to 24.
    public let scans: Int
    /// Scans with a packet.
    public let received: Int
    /// One cell for each counted scan, oldest scan first, `true` for a received packet.
    public let cells: [Bool]
    /// Weakest, mean and strongest RSSI (dBm) of the received scans; `nil` for the old 6-column header
    /// and for an empty field (no received scan).
    public let rssiMin: Int?
    public let rssiMean: Int?
    public let rssiMax: Int?

    public init(slot: Int, mac: String, name: String, scans: Int, received: Int, cells: [Bool],
                rssiMin: Int? = nil, rssiMean: Int? = nil, rssiMax: Int? = nil) {
        self.slot = slot; self.mac = mac; self.name = name; self.scans = scans; self.received = received
        self.cells = cells; self.rssiMin = rssiMin; self.rssiMean = rssiMean; self.rssiMax = rssiMax
    }

    /// `<min> / <mean> / <max> dBm`, `nil` without statistics.
    public var rssiText: String? {
        guard let rssiMin, let rssiMean, let rssiMax else { return nil }
        return "\(rssiMin) / \(rssiMean) / \(rssiMax) dBm"
    }

    public var percent: Int { scans > 0 ? received * 100 / scans : 0 }
    /// Below 50 % of the counted scans (exact compare, like `ReceptionMetrics.Rate.isWeak`).
    public var isWeak: Bool { scans > 0 && received * 100 < ReceptionMetrics.Rate.warnBelowPercent * scans }
}

/// Parsed `RECEPTION` reply (6 columns, or 9 with `rssi_min,rssi_mean,rssi_max`).
public struct ReceptionReply: Equatable {
    public static let header = "slot,mac,name,scans,received,mask"
    /// Header with the optional RSSI columns.
    public static let rssiHeader = header + ",rssi_min,rssi_mean,rssi_max"
    public static let maxScans = 24

    public let rows: [ReceptionRow]

    /// `lines` hold `BEGIN RECEPTION`, the header and the rows (without the `CRC32` line).
    /// Throws `badLine` for a wrong column count, a bad slot, MAC or count, a mask character other than `0` or `1`,
    /// a mask length other than `scans`, a `received` value that differs from the `1` count and a repeated slot.
    public static func parse(lines: [String]) throws -> ReceptionReply {
        guard lines.first == "BEGIN RECEPTION" else { throw ParseError.missingLine("BEGIN RECEPTION") }
        guard lines.count >= 2, lines[1] == header || lines[1] == rssiHeader else { throw ParseError.missingLine(header) }
        let hasRssi = lines[1] == rssiHeader
        let columns = hasRssi ? 9 : 6
        var rows: [ReceptionRow] = []
        var seen = Set<Int>()
        for line in lines.dropFirst(2) {
            let c = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard c.count == columns, let slot = strictInt(c[0]), (1...ReceptionMetrics.slotCount).contains(slot),
                  SlotAssignment.isValidMac(c[1]),
                  let scans = strictInt(c[3]), (0...maxScans).contains(scans),
                  let received = strictInt(c[4]), (0...scans).contains(received),
                  c[5].utf8.count == scans, c[5].utf8.allSatisfy({ $0 == 0x30 || $0 == 0x31 }) else {
                throw ParseError.badLine(line)
            }
            let cells = c[5].utf8.map { $0 == 0x31 }
            guard cells.filter({ $0 }).count == received else { throw ParseError.badLine(line) }
            guard seen.insert(slot).inserted else { throw ParseError.badLine(line) }
            var stats: [Int?] = [nil, nil, nil]
            if hasRssi {
                let fields = Array(c[6...8])
                if !fields.allSatisfy(\.isEmpty) {
                    guard let lo = strictRssi(fields[0]), let mean = strictRssi(fields[1]), let hi = strictRssi(fields[2]),
                          lo <= mean, mean <= hi else { throw ParseError.badLine(line) }
                    stats = [lo, mean, hi]
                }
            }
            rows.append(ReceptionRow(slot: slot, mac: c[1].uppercased(), name: c[2], scans: scans, received: received,
                                     cells: cells, rssiMin: stats[0], rssiMean: stats[1], rssiMax: stats[2]))
        }
        return ReceptionReply(rows: rows)
    }

    /// RSSI in dBm: `0` or `-1` to `-127`, no plus sign, no leading zero (the firmware stores an `int8` of at most 0).
    private static func strictRssi(_ s: String) -> Int? {
        if s == "0" { return 0 }
        guard s.hasPrefix("-"), let v = strictInt(String(s.dropFirst())), (1...127).contains(v) else { return nil }
        return -v
    }

    /// Plain decimal digits without sign or leading zero, like the firmware prints them.
    private static func strictInt(_ s: String) -> Int? {
        guard !s.isEmpty, s.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }), s == "0" || !s.hasPrefix("0") else { return nil }
        return Int(s)
    }
}
