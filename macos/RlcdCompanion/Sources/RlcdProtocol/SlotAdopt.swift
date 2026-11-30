import Foundation

/// Parsed `OK SLOT ADOPT <N> <MAC> <RSSI>` reply: the slot, the adopted MAC and its RSSI in dBm.
public struct SlotAdoptReply: Equatable {
    public let slot: Int
    public let mac: String
    public let rssi: Int

    /// `nil` for each other line, for a slot outside 1 to 10, a bad MAC and a bad RSSI.
    public static func parse(_ line: String) -> SlotAdoptReply? {
        let parts = line.split(separator: " ", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 6, parts[0] == "OK", parts[1] == "SLOT", parts[2] == "ADOPT",
              let slot = Int(parts[3]), String(slot) == parts[3], SlotAssignment.slots.contains(slot),
              SlotAssignment.isValidMac(parts[4]),
              let rssi = Int(parts[5]), String(rssi) == parts[5], rssi < 0, rssi >= -128 else { return nil }
        return SlotAdoptReply(slot: slot, mac: parts[4], rssi: rssi)
    }

    /// `Slot 2: adopted AA:BB:CC:DD:EE:09 (-58 dBm)`.
    public var text: String { "Slot \(slot): adopted \(mac) (\(rssi) dBm)" }
}

/// Rules of the button `Adopt nearest sensor` (`SLOT ADOPT <N>`).
public enum SlotAdopt {
    public static let buttonTitle = "Adopt nearest sensor"
    public static let noCandidateText = "No sensor near the panel"
    public static let ambiguousText = "Move the other sensors away"

    /// True only when the `HELP` reply holds a `SLOT ADOPT` row. Without a `HELP` reply (not read, or an old
    /// firmware) the button stays hidden, because the command is new.
    public static func isListed(_ help: HelpReply?) -> Bool {
        help?.row(forCommand: "SLOT ADOPT") != nil
    }

    /// Text of the confirmation: it names the slot and the keys that go back to the default.
    public static func confirmation(slot: Int) -> String {
        "The panel binds the strongest rejected sensor near it to slot \(slot). "
            + "The keys slot\(slot)_temp_offset_c, slot\(slot)_rh_offset_pct and slot\(slot)_rh_gain go back to the default."
    }
}
