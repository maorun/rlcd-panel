import Foundation

/// Rule for the panel cell field. The USB-only firmware sends the cell percentage 255 (unknown) in each
/// frame; the field is then hidden instead of showing "unknown". It shows again on the first known value.
public enum CellVisibility {
    public static let window: TimeInterval = 24 * 3600

    /// True when the current frame has a cell value, or when a known value arrived within the last 24 hours.
    public static func isVisible(currentCell: Int?, lastKnown: Date?, now: Date) -> Bool {
        if currentCell != nil { return true }
        guard let lastKnown else { return false }
        return now.timeIntervalSince(lastKnown) <= window
    }
}

extension TelemetryLog {
    /// Time of the newest row with a known cell percentage, or `nil` when no row has one.
    public var lastKnownCellTime: Date? {
        rows.last { $0.cellPercent != nil }?.time
    }
}
