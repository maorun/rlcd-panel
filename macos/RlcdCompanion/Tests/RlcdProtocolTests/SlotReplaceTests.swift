import Testing
@testable import RlcdProtocol

struct SlotReplaceTests {
    private let mac = "AA:BB:CC:DD:EE:99"

    private func status(_ lines: [String]) throws -> StatusReply {
        try StatusReply.parse(lines: ["SENSOR 0 Onboard temp=21.4 rh=45.0 bat=-- rssi=-- age=120 state=OK"] + lines
            + ["POWER src=USB v=4.05 pct=88 alerts=00 muted=0"])
    }

    private func sensor(_ n: Int, state: String) -> String {
        "SENSOR \(n) S\(n) temp=22.1 rh=48.5 bat=87 rssi=-61 age=14 state=\(state)"
    }

    @Test func commandText() {
        #expect(ConsoleCommand.slotReplace(2, "aa:bb:cc:dd:ee:99").line == "SLOT REPLACE 2 AA:BB:CC:DD:EE:99")
        #expect(ConsoleCommand.slotReplace(10, mac).line == "SLOT REPLACE 10 AA:BB:CC:DD:EE:99")
        #expect(ConsoleCommand.slotReplace(0, mac).line == nil)
        #expect(ConsoleCommand.slotReplace(11, mac).line == nil)
        #expect(ConsoleCommand.slotReplace(1, "AA:BB").line == nil)
        #expect(ConsoleCommand.slotReplace(1, "00:00:00:00:00:00").line == nil)
    }

    @Test func menuOffersOccupiedEnabledSlotsOnly() throws {
        let st = try status([sensor(1, state: "OK"), sensor(2, state: "EMPTY"), sensor(3, state: "STALE"), sensor(4, state: "OK")])
        let config = try ConfigReply.parse(lines: ["slot4_enabled=0", "slot5_mac=AA:BB:CC:DD:EE:05", "slot5_enabled=1"])
        // Slot 2 is empty, slot 4 is off, slot 5 holds a fixed MAC without a reading and still qualifies.
        #expect(SlotAssignment.replaceSlots(mac: mac, status: st, config: config) == [1, 3, 5])
    }

    @Test func menuSkipsSlotsWhenAnotherSlotHoldsTheMac() throws {
        let st = try status([sensor(1, state: "OK"), sensor(2, state: "OK")])
        let config = try ConfigReply.parse(lines: ["slot2_mac=\(mac)"])
        #expect(SlotAssignment.replaceSlots(mac: mac, status: st, config: config) == [2]) // the own MAC is no duplicate
    }

    @Test func menuIsEmptyWithoutStatusConfigOrValidMac() throws {
        let st = try status([sensor(1, state: "OK")])
        let config = try ConfigReply.parse(lines: ["slot1_enabled=1"])
        #expect(SlotAssignment.replaceSlots(mac: mac, status: nil, config: config).isEmpty)
        #expect(SlotAssignment.replaceSlots(mac: mac, status: st, config: nil).isEmpty)
        #expect(SlotAssignment.replaceSlots(mac: "nope", status: st, config: config).isEmpty)
    }

    @Test func confirmationNamesTheOffsetsThatGoBack() throws {
        let config = try ConfigReply.parse(lines: ["slot3_temp_offset_c=0.8", "slot3_rh_offset_pct=-2.0"])
        let text = SlotAssignment.replaceConfirmation(slot: 3, mac: "aa:bb:cc:dd:ee:99", config: config)
        #expect(text.contains("AA:BB:CC:DD:EE:99"))
        #expect(text.contains("slot3_temp_offset_c (now 0.8) goes back to 0.0"))
        #expect(text.contains("slot3_rh_offset_pct (now -2.0) goes back to 0.0"))
        #expect(text.contains("slot3_rh_gain goes back to 1.00"))
        #expect(text.hasSuffix("The slot name, the 24-hour curves and the week days stay."))
    }

    @Test func errorTexts() {
        #expect(ConsoleCommand.slotReplaceMessage("OK SLOT REPLACE 2") == "Sensor replaced")
        #expect(ConsoleCommand.slotReplaceMessage("ERR DUPLICATE_MAC") == "Another slot already holds this MAC")
        #expect(ConsoleCommand.slotReplaceMessage("ERR NO_CARD") == "The panel found no MicroSD card")
        #expect(ConsoleCommand.slotReplaceMessage("ERR WRITE_FAILED") == "The panel could not write config.ini")
        #expect(ConsoleCommand.slotReplaceMessage("ERR TOO_LARGE") == "config.ini would be too large")
        #expect(ConsoleCommand.slotReplaceMessage("ERR BAD_ARG") == "The panel rejected the slot or the MAC")
        #expect(ConsoleCommand.slotReplaceMessage("ERR READ_ONLY") == "Set ble_console=2 to apply")
        #expect(ConsoleCommand.slotReplaceMessage("ERR OTHER") == "ERR OTHER")
    }
}

@Suite struct ConfigRestoreTests {
    @Test func commandLine() {
        #expect(ConsoleCommand.configRestore.line == "CONFIG RESTORE")
    }

    @Test func messages() {
        #expect(ConsoleCommand.configRestoreMessage("OK CONFIG RESTORE") == "Last change undone")
        #expect(ConsoleCommand.configRestoreMessage("ERR NO_BACKUP") == "No backup to restore")
        #expect(ConsoleCommand.configRestoreMessage("ERR READ_ONLY") == "Set ble_console=2 to apply")
        #expect(ConsoleCommand.configRestoreMessage("ERR NO_CARD") == "The panel found no MicroSD card")
        #expect(ConsoleCommand.configRestoreMessage("ERR WRITE_FAILED") == "The panel could not write config.ini")
        #expect(ConsoleCommand.configRestoreMessage("ERR TOO_LARGE") == "config.ini would be too large")
        #expect(ConsoleCommand.configRestoreMessage("ERR OTHER") == "ERR OTHER")
    }
}
