import Foundation

/// Pure state machine that reports a rise of the abnormal reset count (`RESET abnormal=`).
///
/// The first read only stores the count. A later read gives one notice text when the count is higher than the
/// count of the read before. An equal count and a lower count give no notice. A `nil` reset line, or a `nil` count
/// (`abnormal=--`), gives no notice and keeps the stored count. Same edge rules as `HeatWatch`.
public struct ResetWatch {
    private var previous: Int?

    public init() {}

    /// The notice text when the abnormal count rose since the last read, else `nil`.
    public mutating func update(reset: ResetMetrics?) -> String? {
        guard let reset, let count = reset.abnormalCount else { return nil }
        defer { previous = count }
        guard let previous, count > previous else { return nil }
        return Self.notificationBody(reason: reset.reason)
    }

    public static func notificationBody(reason: String) -> String {
        "Panel restarted after \(reason)"
    }
}
