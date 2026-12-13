import Foundation

/// Daily quiet hours window matching the firmware `QuietHoursWindow` in `audio_alert.h`.
public struct QuietHoursWindow: Equatable, Sendable {
    public static let defaultStartHour = 22
    public static let defaultEndHour = 7

    public let startHour: Int
    public let endHour: Int

    public init(startHour: Int = defaultStartHour, endHour: Int = defaultEndHour) {
        self.startHour = startHour
        self.endHour = endHour
    }

    /// Returns `true` when `hour` (0..23) falls inside the half-open `[startHour, endHour)` window.
    /// Crossing midnight (for example 22..7) is supported. `startHour == endHour` or any
    /// out-of-range hour disables quiet hours and returns `false`.
    public func isActive(hour: Int) -> Bool {
        guard (0...23).contains(hour), (0...23).contains(startHour), (0...23).contains(endHour) else { return false }
        guard startHour != endHour else { return false }
        if startHour < endHour {
            return hour >= startHour && hour < endHour
        }
        return hour >= startHour || hour < endHour
    }

    /// Evaluates quiet hours using the local hour of `date` in `calendar`.
    public func isActive(at date: Date, calendar: Calendar = .current) -> Bool {
        isActive(hour: calendar.component(.hour, from: date))
    }

    /// Formatted `HH:00–HH:00` range, or `Off` when `startHour == endHour`.
    public var summaryText: String {
        guard (0...23).contains(startHour), (0...23).contains(endHour), startHour != endHour else {
            return "Off"
        }
        return String(format: "%02d:00–%02d:00", startHour, endHour)
    }
}
