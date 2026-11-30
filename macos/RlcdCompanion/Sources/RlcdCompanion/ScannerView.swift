import RlcdProtocol
import SwiftUI

/// Lists the sensors in range of the panel and assigns one to a slot. Needs the USB serial link.
struct ScannerView: View {
    @Bindable var model: AppModel
    /// The slot and the scanned MAC that wait for the confirmation of `Replace sensor in slot <N>`.
    @State private var pendingReplace: PendingReplace?
    /// The slot that waits for the confirmation of `Adopt nearest sensor`.
    @State private var pendingAdoptSlot: Int?

    private struct PendingReplace: Identifiable {
        let slot: Int
        let mac: String
        var id: String { "\(slot)-\(mac)" }
    }

    var body: some View {
        GroupBox("Sensor scanner") {
            VStack(alignment: .leading, spacing: 6) {
                SetupAssistantView(model: model)
                HStack {
                    Button("Scan (4 s)") { model.scan() }
                        .disabled(!model.consoleConnected || model.transport != .usb || !model.availability(of: "SCAN").isAvailable)
                    if model.consoleConnected, let why = model.unavailableReason(of: "SCAN") { Text(why).font(.caption).foregroundStyle(.secondary) }
                    Toggle("Repeat (15 s)", isOn: Binding(get: { model.scanSeries.isRunning }, set: { model.setRepeatScan($0) }))
                        .disabled(!model.consoleConnected || model.transport != .usb)
                    Menu("Clear slot") {
                        ForEach(Array(SlotAssignment.slots), id: \.self) { n in
                            Button("Clear slot \(n)") { model.assign(slot: n, mac: nil) }
                        }
                    }
                    .disabled(!model.canSet)
                    // Frees a slot at once (no `slot_release_h` wait); a fixed MAC slot never shows the button.
                    ForEach(model.freeableSlots, id: \.self) { n in
                        Button("Free slot \(n)") { model.clearSlot(n) }
                            .disabled(!model.canSet || !model.isIdle)
                    }
                    // Swaps the data of two slots; the menu shows only for an occupied slot without a fixed MAC.
                    ForEach(model.freeableSlots, id: \.self) { n in
                        Menu("Swap slot \(n)") {
                            ForEach(Array(SlotAssignment.slots).filter { $0 != n && (model.config?.values["slot\($0)_mac"] ?? "").isEmpty }, id: \.self) { m in
                                Button("Swap with slot \(m)") { model.swapSlots(n, m) }
                            }
                        }
                        .disabled(!model.canSet || !model.isIdle)
                    }
                    Menu("Slot on/off") {
                        ForEach(Array(SlotAssignment.slots), id: \.self) { n in
                            Toggle("Slot \(n)", isOn: Binding(
                                get: { SlotAssignment.isEnabled(slot: n, config: model.config) },
                                set: { model.setSlotEnabled(slot: n, enabled: $0) }))
                        }
                    }
                    .disabled(!model.canSet || !model.isIdle || model.config == nil)
                    if model.transport != .usb {
                        Text("SCAN needs the USB serial link.").font(.caption).foregroundStyle(.secondary)
                    }
                }
                if let reason = model.scanSeries.stopReason, !model.scanSeries.isRunning {
                    Text("Repeat stopped: \(Self.text(reason)).").font(.caption).foregroundStyle(.secondary)
                }
                if model.scanResult == nil {
                    // The rows are gone (SET, timeout, ERR) but the series stays visible.
                    ForEach(model.scanSeries.stats, id: \.mac) { st in
                        Text(st.mac).font(.system(.caption, design: .monospaced))
                        seriesView(st)
                    }
                }
                if let scan = model.scanResult {
                    if scan.rows.isEmpty && model.scanSeries.stats.isEmpty { Text("No sensor found.").font(.caption).foregroundStyle(.secondary) }
                    ForEach(scan.sortedByRssi) { row in
                        rowView(row)
                        if let st = model.scanSeries.stats(for: row.mac) { seriesView(st) }
                    }
                    // A MAC that the last scan missed keeps its series.
                    ForEach(model.scanSeries.stats.filter { st in !scan.rows.contains { $0.mac == st.mac } }, id: \.mac) { st in
                        Text(st.mac).font(.system(.caption, design: .monospaced))
                        seriesView(st)
                    }
                    if scan.dropped > 0 {
                        Text("\(scan.dropped) more sensors not listed.").font(.caption).foregroundStyle(.secondary)
                    }
                }
                rejectsBox
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        .onDisappear { model.stopRepeatScan(.viewClosed) }
        .confirmationDialog(
            "Replace sensor?",
            isPresented: Binding(get: { pendingReplace != nil }, set: { if !$0 { pendingReplace = nil } }),
            presenting: pendingReplace
        ) { pending in
            Button("Replace sensor in slot \(pending.slot)", role: .destructive) {
                model.replaceSlot(pending.slot, mac: pending.mac)
            }
            Button("Cancel", role: .cancel) {}
        } message: { pending in
            Text(SlotAssignment.replaceConfirmation(slot: pending.slot, mac: pending.mac, config: model.config))
        }
    }

    /// Packets that the last scan of the panel rejected, with a fix for each reason. Reads only on the button (USB and BLE).
    private var rejectsBox: some View {
        GroupBox("Rejected sensors") {
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Button("Read rejects") { model.readRejects() }
                        .disabled(!model.consoleConnected || !model.isIdle)
                    // Hidden when `HELP` lists no `SLOT ADOPT` row (an old firmware or no `HELP` reply yet).
                    if SlotAdopt.isListed(model.help) {
                        Menu(SlotAdopt.buttonTitle) {
                            ForEach(Array(SlotAssignment.slots), id: \.self) { n in
                                Button("Slot \(n)") { pendingAdoptSlot = n }
                            }
                        }
                        .disabled(!model.canSet || !model.isIdle || !model.availability(of: "SLOT ADOPT 1").isAvailable)
                    }
                }
                if let rejects = model.rejectsResult {
                    if rejects.rows.isEmpty { Text("No packet rejected.").font(.caption).foregroundStyle(.secondary) }
                    ForEach(rejects.rows) { row in rejectRow(row) }
                    if let text = RejectsReply.droppedText(rejects.dropped) {
                        Text(text).font(.caption).foregroundStyle(.secondary)
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        .confirmationDialog(
            SlotAdopt.buttonTitle + "?",
            isPresented: Binding(get: { pendingAdoptSlot != nil }, set: { if !$0 { pendingAdoptSlot = nil } }),
            presenting: pendingAdoptSlot
        ) { slot in
            Button("Adopt nearest sensor in slot \(slot)", role: .destructive) { model.adoptNearest(slot) }
            Button("Cancel", role: .cancel) {}
        } message: { slot in
            Text(SlotAdopt.confirmation(slot: slot))
        }
    }

    private func rejectRow(_ r: RejectRow) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(r.mac).font(.system(.caption, design: .monospaced))
                Text(r.format).font(.caption2).padding(.horizontal, 4)
                    .background(.quaternary, in: RoundedRectangle(cornerRadius: 3))
                Text(r.reason.rawValue)
                Text("x\(r.count)").foregroundStyle(.secondary)
                if let text = RejectsReply.rssiText(r.rssi) { Text(text).foregroundStyle(.secondary) }
                Spacer()
                switch r.reason {
                case .full:
                    ForEach(model.freeableSlots, id: \.self) { n in
                        Button("Free slot \(n)") { model.clearSlot(n) }
                            .disabled(!model.canSet || !model.isIdle)
                    }
                case .unassigned:
                    Menu("Assign to slot") {
                        ForEach(Array(SlotAssignment.slots), id: \.self) { n in
                            Button(SlotAssignment.menuTitle(slot: n, config: model.config) + (SlotAssignment.warning(slot: n, mac: r.mac, config: model.config) != nil ? " (MAC in use)" : "")) {
                                model.assign(slot: n, mac: r.mac, name: model.scanNames[r.mac] ?? "")
                            }
                        }
                    }
                    .disabled(!model.canSet || !model.isIdle)
                case .disabled, .jump, .weak:
                    EmptyView()
                }
            }.font(.callout)
            Text(RejectsReply.advice(r.reason)).font(.caption).foregroundStyle(.secondary)
        }
    }

    private func seriesView(_ s: ScanSeries.Stats) -> some View {
        Text("last \(s.count): min \(s.min) / mean \(String(format: "%.1f", s.mean)) / max \(s.max) dBm, missed \(s.missed) of \(s.scans) scans")
            .font(.caption).foregroundStyle(.secondary)
    }

    private static func text(_ r: ScanSeries.StopReason) -> String {
        switch r {
        case .user: "turned off"
        case .viewClosed: "view closed"
        case .timeout: "10 minutes over"
        case .linkLost: "link lost"
        case .scanFailed: "SCAN failed"
        case .notUsb: "needs USB"
        }
    }

    private func rowView(_ r: ScanRow) -> some View {
        HStack {
            Text(r.mac).font(.system(.caption, design: .monospaced))
            Text(r.format).font(.caption)
            Text("\(r.rssi) dBm").foregroundStyle(.secondary)
            Text(r.temperatureC.map { String(format: "%.1f °C", $0) } ?? "--")
            Text(r.humidityPct.map { String(format: "%.1f %%RH", $0) } ?? "--")
            Text(r.batteryPct.map { String(format: "%.0f %%", $0) } ?? "--")
            Text(r.slot.map { "slot \($0)" } ?? "no slot").foregroundStyle(.secondary)
            Spacer()
            TextField("Name", text: Binding(get: { model.scanNames[r.mac] ?? "" }, set: { model.scanNames[r.mac] = $0 }))
                .textFieldStyle(.roundedBorder).frame(width: 110)
                .help("Optional, up to \(SlotAssignment.maxNameChars) characters: A-Z, 0-9, -. The name belongs to the MAC.")
            Menu("Assign") {
                ForEach(Array(SlotAssignment.slots), id: \.self) { n in
                    Button(SlotAssignment.menuTitle(slot: n, config: model.config) + (SlotAssignment.warning(slot: n, mac: r.mac, config: model.config) != nil ? " (MAC in use)" : "")) {
                        model.assign(slot: n, mac: r.mac, name: model.scanNames[r.mac] ?? "")
                    }
                }
            }
            .disabled(!model.canSet || !model.isIdle)
            // A scanned MAC without a slot can take the place of a defective sensor; the dialog names the offsets that reset.
            let targets = r.slot == nil ? SlotAssignment.replaceSlots(mac: r.mac, status: model.status, config: model.config) : []
            if !targets.isEmpty {
                Menu("Replace") {
                    ForEach(targets, id: \.self) { n in
                        Button("Replace sensor in slot \(n)") { pendingReplace = PendingReplace(slot: n, mac: r.mac) }
                    }
                }
                .disabled(!model.canSet || !model.isIdle)
            }
        }.font(.callout)
    }
}
