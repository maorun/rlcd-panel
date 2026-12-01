import RlcdProtocol
import SwiftUI

/// Compares the sensors with one reference through `CALIB N` and applies the proposed offsets.
struct CalibrationView: View {
    @Bindable var model: AppModel

    var body: some View {
        GroupBox("Calibration assistant") {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Picker("Reference", selection: $model.calibrationReference) {
                        ForEach(model.calibrationSensors, id: \.self) { Text($0 == 0 ? "Onboard" : "Slot \($0)").tag($0) }
                    }.frame(maxWidth: 220)
                        .onChange(of: model.calibrationSensors) { _, sensors in
                            if !sensors.contains(model.calibrationReference) { model.calibrationReference = 0 }
                        }
                    Button("Compare") { model.calibrate(reference: model.calibrationReference) }
                        .disabled(!model.isIdle)
                }
                if let c = model.calibration {
                    Text("Reference: \(c.reference)").font(.caption)
                    if c.sensors.isEmpty && c.skipped.isEmpty && c.excluded.isEmpty {
                        Text("No other sensor.").font(.caption).foregroundStyle(.secondary)
                    }
                    ForEach(Array(c.sensors.enumerated()), id: \.offset) { _, s in sensorRow(s) }
                    if let u = c.usb { usbRow(u) }
                    ForEach(Array(c.skipped.enumerated()), id: \.offset) { _, s in
                        Text("\(s.name): \(s.hours) h, too few common hours (6 needed)")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    ForEach(Array(c.excluded.enumerated()), id: \.offset) { _, e in
                        Text("\(e.name): \(e.reason == .outdoor ? "outdoor sensor" : "stale"), left out")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    ForEach(c.proposals, id: \.key) { p in proposalRow(p) }
                    HStack {
                        Button("Apply selected") { model.applyCalibration() }
                            .disabled(model.calibrationChanges.isEmpty || !model.isIdle)
                        if !model.canSet {
                            Text("The panel may refuse SET (ERR READ_ONLY) over BLE with ble_console below 2.")
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                if let s = model.batchSummary { Text(s).font(.caption).foregroundStyle(.secondary) }
                checkSection
                Divider()
                spreadSection
                Divider()
                saltSection
                Divider()
                frsiSection
                Divider()
                calibAgeSection
                Divider()
                reportSection
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        .onAppear { model.loadCalibrationChecks() }
        .onDisappear { model.stopSaltWatch(.viewClosed) }
    }

    /// Date of the last offset or gain `SET` of each sensor (`CALIB AGE`). A warning shows above `calib_max_age_d` days (default 365, 0 is off).
    @ViewBuilder private var calibAgeSection: some View {
        Text("Calibration age").font(.headline)
        Button("Read calibration age") { model.readCalibAge() }
            .disabled(!model.isIdle || !model.consoleConnected)
        if let r = model.calibAgeResult {
            let known = r.rows.filter { $0.date != nil }
            if known.isEmpty {
                Text("No calibration date stored yet.").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(known) { row in
                let old = row.isOld(limitDays: model.lastConfig?.calibMaxAgeDays ?? CalibrationAgeRow.warnAboveDays)
                HStack(spacing: 4) {
                    if old { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange) }
                    Text("\(Self.sensorLabel(row)): \(row.text)").font(.caption)
                    if old { Text("(over the limit)").font(.caption).foregroundStyle(.orange) }
                }
            }
        }
    }

    private static func sensorLabel(_ row: CalibrationAgeRow) -> String {
        let base = row.sensor == 0 ? "Onboard" : "Slot \(row.sensor)"
        return row.name.isEmpty ? base : "\(base) (\(row.name))"
    }

    /// Result check of the applied proposals: after the wait of its record the button sends the same command again.
    @ViewBuilder private var checkSection: some View {
        if !model.calibrationCheckRecords.isEmpty {
            let _ = model.now // the 30 s tick of the model refreshes the wait text
            Divider()
            Text("Result check").font(.headline)
            ForEach(model.calibrationCheckRecords, id: \.sensor) { record in
                HStack {
                    Text("\(record.sensor): \(record.changes.map { "\($0.key) \($0.old) -> \($0.new)" }.joined(separator: ", "))")
                        .font(.system(.caption, design: .monospaced))
                    if let hours = model.calibrationChecks.status(of: record) {
                        Text("Check in \(hours) h").font(.caption).foregroundStyle(.secondary)
                    } else {
                        Button("Check result") { model.checkCalibration(sensor: record.sensor) }
                            .disabled(!model.isIdle)
                    }
                    if let result = model.calibrationCheckResults[record.sensor],
                       !(model.calibrationChecks.status(of: record) == nil && { if case .tooEarly = result { return true } else { return false } }()) {
                        Text(result.text).font(.caption).foregroundStyle(result == .good ? .green : .orange)
                    }
                }
            }
        }
    }

    /// Co-location check: all sensors at one place for 6 hours, then `SPREAD` shows the deviation of each sensor.
    private var spreadSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Co-location check").font(.headline)
            Text(model.spreadHours == ConsoleCommand.spreadQuickTag
                 ? "Put all sensors at one place for 1 hour (Quick), then read the deviation of each sensor."
                 : "Put all sensors at one place for \(model.spreadHours) hours, then read the deviation of each sensor.")
                .font(.caption).foregroundStyle(.secondary)
            Picker("Window", selection: $model.spreadHours) {
                ForEach(ConsoleCommand.spreadWindows, id: \.self) { Text("\($0) h").tag($0) }
                Text("Quick (1 h)").tag(ConsoleCommand.spreadQuickTag)
            }
            .pickerStyle(.segmented)
            .frame(maxWidth: 320)
            .disabled(!model.isIdle)
            .onChange(of: model.spreadHours) { _, hours in
                if hours == ConsoleCommand.spreadQuickTag { model.refreshPowerForQuick() }
            }
            let quickBlock = model.spreadHours == ConsoleCommand.spreadQuickTag
                ? ConsoleCommand.spreadQuickBlockText(powerSource: model.status?.powerSource) : nil
            Button("Read spread") { model.spreadCheck() }
                .disabled(!model.isIdle || quickBlock != nil)
            if let quickBlock { Text(quickBlock).font(.caption).foregroundStyle(.orange) }
            if let reply = model.spread {
                switch reply.outcome {
                case let .measured(sensors, tempMedian, rhMedian, rows):
                    Text("\(sensors) sensors, median \(String(format: "%.1f", tempMedian)) °C, "
                         + "\(String(format: "%.1f", rhMedian)) %RH").font(.callout)
                    Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 2) {
                        GridRow {
                            Text("Sensor"); Text("Temp dev (°C)"); Text("RH dev (%RH)"); Text("")
                        }.font(.caption).foregroundStyle(.secondary)
                        ForEach(Array(rows.enumerated()), id: \.offset) { _, row in spreadRow(row) }
                    }
                    ForEach(reply.proposals, id: \.sensor) { p in spreadProposalRow(p) }
                    if !reply.proposals.isEmpty {
                        Button("Apply selected offsets") { model.applySpread() }
                            .disabled(model.spreadChanges.isEmpty || !model.isIdle)
                    }
                case let .quickSkipped(samples):
                    Text("Quick: \(samples) of \(ConsoleCommand.spreadQuickSamples) samples. Keep the sensors together for 1 hour on USB power.")
                        .font(.caption).foregroundStyle(.secondary)
                case let .skipped(sensors):
                    Text(model.spreadReplyHours == ConsoleCommand.spreadQuickTag
                         ? "\(sensors) sensors have 1 hour of data (3 needed). Put 3 or more sensors at one place for 1 hour."
                         : "\(sensors) sensors have \(model.spreadReplyHours) hours of data (3 needed). Put 3 or more sensors at one place for \(model.spreadReplyHours) hours.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }

    private func spreadProposalRow(_ p: SpreadProposal) -> some View {
        Toggle(isOn: Binding(
            get: { model.spreadSelection.contains(p.sensor) },
            set: { on in
                if on { model.spreadSelection.insert(p.sensor) } else { model.spreadSelection.remove(p.sensor) }
            })) {
            Text("\(p.tempKey) = \(p.tempValue), \(p.rhKey) = \(p.rhValue)")
                .font(.system(.caption, design: .monospaced))
        }
    }

    private func spreadRow(_ row: SensorSpread) -> some View {
        GridRow {
            Text(row.name)
            Text(String(format: "%+.1f", row.tempDev))
            Text(String(format: "%+.1f", row.rhDev))
            HStack {
                if row.isOutlier {
                    Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                        .help("Outlier: more than 0.5 °C or 3.0 %RH from the median")
                    if let slot = row.slot {
                        Button("Salt check") { model.saltSensor = slot }
                            .disabled(!model.calibrationSensors.contains(slot))
                    }
                }
            }
        }.font(.system(.caption, design: .monospaced))
    }

    /// Humidity check of one sensor in a closed box with saturated sodium chloride (6 hours at least).
    private var saltSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Salt check").font(.headline)
            Text("Put one sensor in a closed box with saturated sodium chloride for 6 hours at least, then check it.")
                .font(.caption).foregroundStyle(.secondary)
            HStack {
                Picker("Sensor", selection: $model.saltSensor) {
                    ForEach(model.calibrationSensors, id: \.self) { Text($0 == 0 ? "Onboard" : "Slot \($0)").tag($0) }
                }.frame(maxWidth: 220)
                    .disabled(model.saltProgress.isRunning) // the watch counts the hours of this sensor
                    .onChange(of: model.calibrationSensors) { _, sensors in
                        if !sensors.contains(model.saltSensor) { model.saltSensor = 0 }
                    }
                Button("Check NaCl") { model.saltCheck(sensor: model.saltSensor) }
                    .disabled(!model.isIdle || (model.saltProgress.isRunning && !model.saltProgress.isReady))
                Button("Check MgCl2") { model.saltMagnesiumCheck(sensor: model.saltSensor) }
                    .disabled(!model.isIdle)
            }
            Toggle("Watch salt test", isOn: Binding(
                get: { model.saltProgress.isRunning },
                set: { model.setSaltWatch($0, sensor: model.saltSensor) }))
            if model.saltProgress.isRunning || model.saltProgress.stopReason != nil {
                Text("\(model.saltProgress.isRunning ? "Sensor \(model.saltWatchSensor): " : "")" + model.saltProgress.text + (model.saltProgress.isReady ? "" : ", \(model.saltProgress.hoursRemaining) h to go"))
                    .font(.caption)
                if let reason = model.saltProgress.stopReason, !model.saltProgress.isRunning {
                    Text(Self.text(reason)).font(.caption).foregroundStyle(.secondary)
                }
            }
            if let reply = model.salt {
                switch reply.outcome {
                case let .measured(m, proposal):
                    Text("\(m.name): \(m.hours) h, mean \(String(format: "%.1f", m.rhMean)) %RH at "
                         + "\(String(format: "%.1f", m.tempMean)) °C, span \(String(format: "%.1f", m.rhSpan)) %RH, "
                         + "reference \(String(format: "%.1f", m.reference)) %RH")
                        .font(.callout)
                    if let p = proposal {
                        Toggle(isOn: $model.saltSelected) {
                            Text("\(p.key) = \(p.value)").font(.system(.caption, design: .monospaced))
                        }
                        Button("Apply proposal") { model.applySalt() }
                            .disabled(model.saltChanges.isEmpty || !model.isIdle)
                    }
                case let .skipped(name, hours):
                    Text("\(name): \(hours) h, too few samples (6 needed)").font(.caption).foregroundStyle(.secondary)
                case let .unstable(name, span):
                    Text("\(name): humidity span \(String(format: "%.1f", span)) %RH is above 1.0 %RH, wait and check again")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            twoPointSection
            Divider()
            batterySection
        }
    }

    /// Battery voltage: the user measures the cell with a multimeter; the panel proposes `battery_offset_mv`.
    private var batterySection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Battery voltage").font(.headline)
            Text("Measure the cell with a multimeter on battery power (not on USB power) and enter the value in mV.")
                .font(.caption).foregroundStyle(.secondary)
            HStack {
                TextField("Measured (mV)", text: $model.batteryMeasuredText).frame(maxWidth: 140)
                    .disabled(!model.isIdle) // a late reply must match the typed value
                Button("Read panel value") { model.batteryCalibrate() }
                    .disabled(!model.isIdle || model.batteryMeasuredMillivolts == nil)
            }
            if let r = model.batteryCal {
                Text("Panel \(r.panel) mV, measured \(r.measured) mV, active offset \(r.offset) mV")
                    .font(.callout)
                Text("\(r.proposal.key) = \(r.proposal.value)").font(.system(.caption, design: .monospaced))
                Button("Apply battery offset") { model.applyBatteryCal() }
                    .disabled(model.batteryCalChanges.isEmpty || !model.isIdle)
            }
        }
    }

    /// Markdown record of the last reads (`VERSION`, `CONFIG CHANGED`, `SPREAD`, `SALT`); a part not read shows `--`.
    private var reportSection: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Calibration report").font(.headline)
            Text("Uses the last reads of VERSION, CONFIG CHANGED, spread and salt check. Read them first; a missing part shows --. Any SET clears the CONFIG CHANGED read, so read it again after an apply.")
                .font(.caption).foregroundStyle(.secondary)
            Button("Save report…") { model.saveCalibrationReport() }
        }
    }

    /// Wall factor from the last 3 to 24 hours of a room sensor, a wall slot and the outdoor slot (`FRSI R W`).
    private var frsiSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Wall factor").font(.headline)
            Text("Put one slot sensor on the inner wall surface and use a day with 10 °C or more between room and outdoor.")
                .font(.caption).foregroundStyle(.secondary)
            HStack {
                Picker("Room", selection: $model.frsiRoom) {
                    ForEach(model.calibrationSensors, id: \.self) { Text($0 == 0 ? "Onboard" : "Slot \($0)").tag($0) }
                }.frame(maxWidth: 180)
                    .onChange(of: model.calibrationSensors) { _, sensors in
                        if !sensors.contains(model.frsiRoom) { model.frsiRoom = 0 }
                    }
                Picker("Wall", selection: $model.frsiWall) {
                    ForEach(model.calibrationSensors.filter { $0 > 0 }, id: \.self) { Text("Slot \($0)").tag($0) }
                }.frame(maxWidth: 180)
                    .onChange(of: model.calibrationSensors) { _, sensors in
                        if !sensors.contains(model.frsiWall) { model.frsiWall = 1 }
                    }
                Picker("Window", selection: $model.frsiHours) {
                    ForEach(ConsoleCommand.frsiWindows, id: \.self) { Text("\($0) h").tag($0) }
                }
                .pickerStyle(.segmented)
                .frame(maxWidth: 220)
                .disabled(!model.isIdle)
                Button("Check wall") { model.frsiCheck(room: model.frsiRoom, wall: model.frsiWall) }
                    .disabled(!model.isIdle)
            }
            if let reply = model.frsi {
                switch reply.outcome {
                case let .measured(m, proposal):
                    Text("\(m.room) to \(m.wall): \(m.hours) h, factor \(String(format: "%.2f", m.frsi)), "
                         + "span \(String(format: "%.2f", m.span)), room minus outdoor \(String(format: "%.1f", m.deltaC)) °C")
                        .font(.callout)
                    if let p = proposal {
                        Text("\(p.key) = \(p.value)").font(.system(.caption, design: .monospaced))
                        Button("Apply wall factor") { model.applyFrsi() }
                            .disabled(model.frsiChanges.isEmpty || !model.isIdle)
                    }
                case let .skipped(hours):
                    Text(FrsiReply.skipText(hours: hours, requested: model.frsiReplyHours)).font(.caption).foregroundStyle(.secondary)
                case let .unstable(span):
                    Text("Factor span \(span.map { String(format: "%.2f", $0) } ?? "--") is above 0.10, wait and check again")
                        .font(.caption).foregroundStyle(.secondary)
                case .lowDelta:
                    Text(FrsiReply.errorText("ERR LOW_DELTA")).font(.caption).foregroundStyle(.secondary)
                case .noOutdoor:
                    Text(FrsiReply.errorText("ERR NO_OUTDOOR")).font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }

    /// Gain and offset from the NaCl check (about 75 %RH) and the MgCl2 check (about 33 %RH) of the same sensor.
    @ViewBuilder private var twoPointSection: some View {
        if let mg = model.saltMagnesium, case let .measured(m, _) = mg.outcome {
            Text("MgCl2: \(m.name), mean \(String(format: "%.1f", m.rhMean)) %RH, reference \(String(format: "%.1f", m.reference)) %RH")
                .font(.callout)
        } else if let mg = model.saltMagnesium {
            Text(describe(mg.outcome)).font(.caption).foregroundStyle(.secondary)
        }
        if let two = model.twoPoint {
            Text("Two-point calibration").font(.headline)
            switch two {
            case let .success(r):
                Text("Raw means \(String(format: "%.1f", r.rawNaCl)) and \(String(format: "%.1f", r.rawMgCl2)) %RH")
                    .font(.caption).foregroundStyle(.secondary)
                Text("\(r.gainKey) = \(r.gain)\n\(r.offsetKey) = \(r.offset)").font(.system(.caption, design: .monospaced))
            case let .failure(failure):
                Text(failure.text).font(.caption).foregroundStyle(.red)
            }
            Button("Apply two-point result") { model.applyTwoPoint() }
                .disabled(!model.isIdle)
            if let text = model.twoPointMessage { Text(text).font(.caption).foregroundStyle(.red) }
        }
    }

    private static func text(_ r: SaltProgress.StopReason) -> String {
        switch r {
        case .user: return "Watch stopped."
        case .viewClosed: return "Watch stopped: the view closed."
        case .timeout: return "Watch stopped after 8 hours."
        case .linkLost: return "Watch stopped: the link was lost."
        case .replyFailed: return "Watch stopped: the panel gave no usable HISTORY reply."
        }
    }

    private func describe(_ outcome: SaltReply.Outcome) -> String {
        switch outcome {
        case let .skipped(name, hours): return "\(name): \(hours) h, too few samples (6 needed)"
        case let .unstable(name, span): return "\(name): humidity span \(String(format: "%.1f", span)) %RH is above 1.0 %RH, wait and check again"
        case .measured: return ""
        }
    }

    private func sensorRow(_ s: CalibrationReply.Sensor) -> some View {
        Text("\(s.name): \(s.hours) h, diff \(String(format: "%+.1f", s.tempDiff)) °C / \(String(format: "%+.1f", s.rhDiff)) %RH, "
             + "offset now \(String(format: "%.1f", s.tempOffset)) °C / \(String(format: "%.1f", s.rhOffset)) %RH")
            .font(.callout)
    }

    private func usbRow(_ u: CalibrationReply.UsbSplit) -> some View {
        let diff = u.usbTempDiff.map { String(format: "%+.1f °C", $0) } ?? "not enough hours (3 USB and 3 battery needed)"
        return Text("Onboard on USB power: \(u.usbHours) h, on battery: \(u.batHours) h, USB difference \(diff), "
                    + "usb offset now \(String(format: "%.1f", u.usbTempOffset)) °C")
            .font(.callout)
    }

    private func proposalRow(_ p: CalibrationReply.Proposal) -> some View {
        Toggle(isOn: Binding(
            get: { model.calibrationSelection.contains(p.key) },
            set: { on in
                if on { model.calibrationSelection.insert(p.key) } else { model.calibrationSelection.remove(p.key) }
            })) {
            Text("\(p.key) = \(p.value)").font(.system(.caption, design: .monospaced))
        }
    }
}
