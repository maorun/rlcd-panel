import Foundation

public enum ConfigBackupError: Error, Equatable, Sendable {
    case tooLarge
    case notText

    public var text: String {
        switch self {
        case .tooLarge: return "File above \(ConfigBackup.maxBytes) bytes"
        case .notText: return "File is not UTF-8 text"
        }
    }
}

/// One line of a backup file that the parser rejects.
public struct ConfigBackupRejectedLine: Equatable, Sendable {
    public let line: Int
    public let key: String?
    public let reason: String
    /// `line N: reason`.
    public var text: String { "line \(line): \(reason)" }
}

/// Backup and restore of `config.ini`: same line rules as `DeviceConfigParser` and `docs/config.example.ini`.
/// The backup holds the schema keys only, so it never holds Wi-Fi credentials.
/// Limit: an empty name is a comment line, so a restore keeps the name that the panel has now (the console cannot clear a name).
public enum ConfigBackup {
    /// `DeviceConfigParser::MAX_FILE_SIZE` of the firmware.
    public static let maxBytes = 8192

    public struct Parsed: Equatable, Sendable {
        /// Valid values of known keys. A later line of the same key wins.
        public let values: [String: String]
        public let rejected: [ConfigBackupRejectedLine]

        /// Changes against the current values, in schema order. A key absent from the file stays as it is.
        public func changes(current: [String: String]) -> [ConfigChange] {
            ConfigSchema.diff(old: current, new: current.merging(values) { _, new in new })
        }
    }

    /// Text of a backup: each schema key once, in schema order, `key=value`, LF line ends.
    /// A key that `values` lacks gets the schema default. Keys outside the schema are dropped.
    /// A value that the schema rejects (an empty name) stays a comment line `# key=`, as in the template.
    public static func render(values: [String: String]) -> String {
        ConfigSchema.entries.map { entry in
            let value = values[entry.key] ?? entry.defaultValue
            let valid = ConfigSchema.validate(key: entry.key, value: value) == nil
            return "\(valid ? "" : "# ")\(entry.key)=\(value)\n"
        }.joined()
    }

    /// `DeviceConfigParser::trim`: cut blanks, tabs, CR and LF from both ends of a line, key or value.
    private static func trimmed(_ s: Substring) -> String {
        let blanks: Set<UInt8> = [0x20, 0x09, 0x0D, 0x0A]
        var b = s.utf8[...]
        while let f = b.first, blanks.contains(f) { b = b.dropFirst() }
        while let l = b.last, blanks.contains(l) { b = b.dropLast() }
        return String(Substring(b))
    }

    public static func parse(_ data: Data) throws -> Parsed {
        guard data.count <= maxBytes else { throw ConfigBackupError.tooLarge }
        // The firmware skips a UTF-8 byte order mark (`EF BB BF`), so the line numbers stay equal.
        let body = data.starts(with: [0xEF, 0xBB, 0xBF]) ? data.dropFirst(3) : data[...]
        guard let text = String(data: body, encoding: .utf8) else { throw ConfigBackupError.notText }
        var values: [String: String] = [:]
        var rejected: [ConfigBackupRejectedLine] = []
        // Split on the byte `\n` so that `\r\n` (a Swift grapheme) is cut the same way.
        let lines = text.utf8.split(separator: UInt8(ascii: "\n"), omittingEmptySubsequences: false)
        for (i, raw) in lines.enumerated() {
            let line = trimmed(Substring(raw))
            let number = i + 1
            if line.isEmpty || line.hasPrefix("#") || line.hasPrefix(";") { continue }
            // Search the bytes like `memchr`: a combining mark after `=` must not hide it.
            guard let eqByte = line.utf8.firstIndex(of: UInt8(ascii: "=")) else {
                rejected.append(.init(line: number, key: nil, reason: "No key=value"))
                continue
            }
            let key = trimmed(Substring(line.utf8[..<eqByte]))
            let value = trimmed(Substring(line.utf8[line.utf8.index(after: eqByte)...]))
            guard ConfigSchema.entry(for: key) != nil else { continue } // unknown keys are no errors
            if let err = ConfigSchema.validate(key: key, value: value) {
                rejected.append(.init(line: number, key: key, reason: "\(key): \(err.text)"))
            } else {
                values[key] = value
            }
        }
        return Parsed(values: values, rejected: rejected)
    }
}

/// One row of the `CONFIG BACKUP` reply: a key that `CONFIG RESTORE` would change.
public struct ConfigBackupRow: Equatable, Sendable {
    public let key: String
    public let current: String
    public let backup: String

    public init(key: String, current: String, backup: String) {
        self.key = key
        self.current = current
        self.backup = backup
    }

    /// `key: current -> backup`; an empty value shows as `(empty)`.
    public var text: String {
        "\(key): \(current.isEmpty ? "(empty)" : current) -> \(backup.isEmpty ? "(empty)" : backup)"
    }
}

/// What the `Undo last change` confirmation shows, decided by the reply to `CONFIG BACKUP`.
public enum UndoPreview: Equatable, Sendable {
    /// The undo changes these keys.
    case rows([ConfigBackupRow])
    /// No backup, or a backup equal to `config.ini`: the undo changes nothing, so the button stays off.
    case nothingToUndo
    /// The firmware has no usable preview (`ERR BAD_ARG`, an unknown command or another error): the old confirmation text.
    case unavailable
    /// The card failed (`ERR NO_CARD`, `ERR READ_FAILED`): `CONFIG RESTORE` fails too, so no confirmation opens.
    case failed(String)

    /// Rows that the confirmation lists at most.
    public static let maxShownRows = 8

    /// Preview for a one-line reply. `ERR NO_BACKUP` ends the undo, a card error blocks it, any other text keeps the old confirmation.
    public static func from(status: String) -> UndoPreview {
        switch status {
        case "ERR NO_BACKUP": return .nothingToUndo
        case "ERR NO_CARD", "ERR READ_FAILED": return .failed(status)
        default: return .unavailable
        }
    }

    /// True when the confirmation dialog opens.
    public var opensConfirmation: Bool {
        switch self {
        case .rows, .unavailable: return true
        case .nothingToUndo, .failed: return false
        }
    }

    /// Lines for the confirmation (`count`, then at most `maxShownRows` rows and `+N more`); `nil` without rows.
    public var summary: String? {
        guard case let .rows(rows) = self else { return nil }
        let shown = rows.prefix(Self.maxShownRows).map(\.text).joined(separator: "\n")
        let more = rows.count > Self.maxShownRows ? "\n+\(rows.count - Self.maxShownRows) more" : ""
        return "\(rows.count) key(s) change (current -> backup):\n\(shown)\(more)"
    }

    /// Preview for a `CONFIG BACKUP` frame; a frame that does not parse keeps the old confirmation.
    public static func from(lines: [String]) -> UndoPreview {
        guard let rows = try? ConfigBackupReply.parse(lines: lines) else { return .unavailable }
        return rows.isEmpty ? .nothingToUndo : .rows(rows)
    }
}

/// Parser of the `CONFIG BACKUP` reply (`SerialConsoleRunner::showConfigBackup` of the firmware): `BEGIN CONFIG BACKUP`,
/// the header `key,current,backup`, one row for each key that differs, `END CONFIG BACKUP <N>` and the `CRC32` line.
public enum ConfigBackupReply {
    public static let header = "key,current,backup"

    /// `lines` hold the reply without the `CRC32` line (`ReplyAssembler` checks it). A missing `BEGIN`, header or `END`
    /// line, a row without exactly 3 columns, an unknown or repeated key and a count that differs from the row count
    /// throw `ParseError`.
    public static func parse(lines: [String]) throws -> [ConfigBackupRow] {
        guard lines.first == "BEGIN CONFIG BACKUP" else { throw ParseError.missingLine("BEGIN CONFIG BACKUP") }
        guard lines.count >= 2, lines[1] == header else { throw ParseError.missingLine(header) }
        guard lines.count >= 3, let end = lines.last, end.hasPrefix("END CONFIG BACKUP ") else {
            throw ParseError.missingLine("END CONFIG BACKUP")
        }
        let number = end.dropFirst("END CONFIG BACKUP ".count)
        // No sign, no leading zero, digits only.
        guard !number.isEmpty, number.utf8.allSatisfy({ (0x30...0x39).contains($0) }),
              number == "0" || number.first != "0", let count = Int(number) else { throw ParseError.badLine(end) }
        var rows: [ConfigBackupRow] = []
        var seen = Set<String>()
        for line in lines[2..<(lines.count - 1)] {
            let cols = line.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard cols.count == 3, ConfigSchema.entry(for: cols[0]) != nil, seen.insert(cols[0]).inserted else {
                throw ParseError.badLine(line)
            }
            rows.append(ConfigBackupRow(key: cols[0], current: cols[1], backup: cols[2]))
        }
        guard rows.count == count else { throw ParseError.badLine(end) }
        return rows
    }
}
