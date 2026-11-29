import Foundation

/// Assigns a scanned sensor to a registry slot through `SET slot<N>_mac=<MAC>`.
public enum SlotAssignment {
    public static let slots = 1...10

    public static func key(slot: Int) -> String? { slots.contains(slot) ? "slot\(slot)_mac" : nil }

    public static func isMacKey(_ key: String) -> Bool { slots.contains { key == "slot\($0)_mac" } }

    /// `AA:BB:CC:DD:EE:FF`, six hex pairs, either case.
    public static func isValidMac(_ mac: String) -> Bool {
        let parts = mac.split(separator: ":", omittingEmptySubsequences: false)
        return parts.count == 6 && parts.allSatisfy { $0.utf8.count == 2 && $0.allSatisfy(\.isHexDigit) }
    }

    /// The `SET` command for one slot. `mac == nil` clears the slot (empty value). `nil` for a bad slot or MAC.
    public static func command(slot: Int, mac: String?) -> ConsoleCommand? {
        guard let key = key(slot: slot) else { return nil }
        guard let mac else { return .set(key: key, value: "") }
        let value = mac.uppercased()
        guard ConfigSchema.validate(key: key, value: value) == nil, !value.isEmpty else { return nil } // also refuses 00:00:00:00:00:00
        return .set(key: key, value: value)
    }

    /// `DeviceConfig::NAME_MAX_CHARS`.
    public static let maxNameChars = 12

    /// The commands that bind a name to a sensor: `SET slotN_mac=<MAC>`, then `SET slotN_name=<name>` for a
    /// name that is not empty. The name is upper-cased (the firmware font has no lowercase letters). `nil` for
    /// a bad slot or MAC, a name above 12 characters, a name with a space or `=`, a name the firmware rejects,
    /// or a command line above 40 bytes.
    public static func batch(slot: Int, mac: String, name: String?) -> [ConsoleCommand]? {
        guard let macCommand = command(slot: slot, mac: mac) else { return nil }
        var commands = [macCommand]
        if let name, !name.isEmpty {
            let value = name.uppercased()
            guard value.count <= maxNameChars, !value.contains(" "), !value.contains("="),
                  ConfigSchema.validate(key: "slot\(slot)_name", value: value) == nil else { return nil }
            commands.append(.set(key: "slot\(slot)_name", value: value))
        }
        return fitsConsoleLine(commands) ? commands : nil
    }

    /// True when the console takes each command (no white space, no empty value, at most 40 bytes).
    public static func fitsConsoleLine(_ commands: [ConsoleCommand]) -> Bool {
        commands.allSatisfy { $0.line != nil }
    }

    /// Slots other than `slot` that already hold `mac` as a fixed MAC (`config` values). The firmware rejects this `SET`.
    public static func conflicts(slot: Int, mac: String, config: ConfigReply?) -> [Int] {
        let target = mac.uppercased()
        return slots.filter { other in
            other != slot && config?.values["slot\(other)_mac"]?.uppercased() == target
        }
    }

    /// Warning text for a MAC that another slot holds, `nil` without a conflict.
    public static func warning(slot: Int, mac: String, config: ConfigReply?) -> String? {
        let other = conflicts(slot: slot, mac: mac, config: config)
        guard !other.isEmpty else { return nil }
        return "Slot \(other.map(String.init).joined(separator: ", ")) already holds \(mac.uppercased()). The firmware rejects a duplicate MAC."
    }

    /// True unless the cached `CONFIG` holds `slot<N>_enabled=0`. A missing key or reply is the firmware default 1.
    public static func isEnabled(slot: Int, config: ConfigReply?) -> Bool {
        config?.values["slot\(slot)_enabled"] != "0"
    }

    /// `SET slot<N>_enabled=<0|1>`. `nil` for a bad slot, without a `CONFIG` reply (the current value is unknown)
    /// and for a slot that already holds the value.
    public static func enableCommand(slot: Int, enabled: Bool, config: ConfigReply?) -> ConsoleCommand? {
        guard slots.contains(slot), let config, isEnabled(slot: slot, config: config) != enabled else { return nil }
        return .set(key: "slot\(slot)_enabled", value: enabled ? "1" : "0")
    }

    /// Text for a MAC assignment to a disabled slot, `nil` for an enabled slot. The firmware accepts the `SET`
    /// but never shows the slot (`RejectReason.disabled`).
    public static func disabledWarning(slot: Int, config: ConfigReply?) -> String? {
        isEnabled(slot: slot, config: config) ? nil : "Slot \(slot) is Off. Turn it on before you assign a MAC."
    }

    /// Menu title of a slot: `Slot N`, with ` (Off)` for a disabled slot.
    public static func menuTitle(slot: Int, config: ConfigReply?) -> String {
        "Slot \(slot)" + (isEnabled(slot: slot, config: config) ? "" : " (Off)")
    }

    /// Slots that the menu `Replace sensor in slot <N>` offers for the scanned `mac`. A slot qualifies when it is
    /// enabled, holds a sensor (a reading in `STATUS` that is not `EMPTY`, or a fixed MAC in `CONFIG`) and no other slot
    /// holds `mac`. Empty without `CONFIG` or `STATUS`: the offsets and the state of a slot are unknown then.
    public static func replaceSlots(mac: String, status: StatusReply?, config: ConfigReply?) -> [Int] {
        guard let status, let config, isValidMac(mac) else { return [] }
        return slots.filter { slot in
            let fixed = !(config.values["slot\(slot)_mac"] ?? "").isEmpty
            let occupied = fixed || status.sensors.contains { $0.index == slot && $0.state != "EMPTY" }
            return occupied && isEnabled(slot: slot, config: config) && conflicts(slot: slot, mac: mac, config: config).isEmpty
        }
    }

    /// The keys that `SLOT REPLACE` writes back to the default, with the default values.
    static let replaceDefaults: [(suffix: String, text: String)] = [
        ("temp_offset_c", "0.0"), ("rh_offset_pct", "0.0"), ("rh_gain", "1.00"),
    ]

    /// Confirmation text of `Replace sensor in slot <N>`: names each offset and the gain that go back to the default,
    /// with the stored value when `CONFIG` holds one, and what the panel keeps.
    public static func replaceConfirmation(slot: Int, mac: String, config: ConfigReply?) -> String {
        let lines = replaceDefaults.map { item -> String in
            let key = "slot\(slot)_\(item.suffix)"
            let current = config?.values[key].map { " (now \($0))" } ?? ""
            return "\(key)\(current) goes back to \(item.text)"
        }
        return "Slot \(slot) takes the sensor \(mac.uppercased()).\n" + lines.joined(separator: "\n")
            + "\nThe slot name, the 24-hour curves and the week days stay."
    }

    /// `SCAN` runs only on the USB serial link; the firmware replies `ERR NOT_OVER_BLE` on BLE.
    public static func scanAllowed(onUsb: Bool) -> Bool { onUsb }
    /// `SCREEN` answers `ERR NOT_OVER_BLE` on BLE: send it on the USB serial link only.
    public static func screenAllowed(onUsb: Bool) -> Bool { onUsb }
    /// The scan takes about 4 s. The 10 s reply timeout leaves room for it; each received chunk restarts the timer.
    public static let scanTimeoutSeconds = 10
    public static let defaultTimeoutSeconds = 10
    /// `SELFTEST` runs a 1 s microphone window, a 1 s BLE scan and a card mount.
    public static let selfTestTimeoutSeconds = 20
    /// `VERIFY` mounts the card and reads the whole file before the first reply byte.
    public static let verifyTimeoutSeconds = 60
    /// `NTP SYNC` blocks the panel for about 14 s.
    public static let ntpSyncTimeoutSeconds = 30
    /// `NTP SYNC` answers `ERR NOT_OVER_BLE` on BLE: send it on the USB serial link only.
    public static func ntpSyncAllowed(onUsb: Bool) -> Bool { onUsb }

    /// `REBOOT` answers `ERR NOT_OVER_BLE` on BLE: send it on the USB serial link only.
    public static func rebootAllowed(onUsb: Bool) -> Bool { onUsb }

    /// Seconds to wait for the reply of a command.
    public static func timeoutSeconds(for command: ConsoleCommand) -> Int {
        switch command {
        case .scan: return scanTimeoutSeconds
        case .ntpSync: return ntpSyncTimeoutSeconds
        case .selfTest: return selfTestTimeoutSeconds
        case .verify: return verifyTimeoutSeconds
        default: return defaultTimeoutSeconds
        }
    }
}
