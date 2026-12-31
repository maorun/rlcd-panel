import Foundation
import Observation
import RlcdProtocol
import UserNotifications
import AppKit
import UniformTypeIdentifiers
import WidgetKit

enum Transport: String, CaseIterable { case bluetooth = "Bluetooth", usb = "USB serial" }

/// State of the app. The model sends a console command only for a user action.
@Observable
@MainActor
final class AppModel: ConsoleLinkDelegate {
    var frame: TelemetryFrame?
    var frameDate: Date?
    var rssi: Int?
    var bluetoothState = "Starting"
    var consoleAvailable = false
    var consoleState = "Console not connected"
    var consoleConnected = false
    var transport: Transport = .bluetooth
    var status: StatusReply?
    var history: [HistoryRow] = []
    var week: [WeekRow] = []
    /// Rows for the 7-day charts, downsampled; refreshed when the log changes.
    var chartRows: [TelemetryLogRow] = []
    /// Local telemetry history (7 days), saved at most once a minute.
    private let logStore = TelemetryLogStore()
    var telemetryLog: TelemetryLog { logStore.log }
    /// Seven days with one sample each 15 minutes for each tile of both frame pages.
    private let historyStore = TelemetryHistoryStore()
    var telemetryHistory: TelemetryHistory { historyStore.history }
    private(set) var historyRevision = 0
    var events: [EventRow] = []
    /// The newest events for the menu bar, from `EVENTS 5`.
    var recentEvents = RecentEvents.empty
    /// Selected category of the event list; `nil` shows all events.
    var eventCategory: EventFilter.Category?
    var filteredEvents: [EventRow] {
        EventFilter.apply(events, eventCategory.map { [$0] } ?? [])
    }
    var config: ConfigReply?
    /// The last `CONFIG` reply; a link reset keeps it (a panel change clears it), so the menu bar keeps names and `temp_unit`.
    private(set) var lastConfig: ConfigReply?
    var diagnostics: DiagnosticsReply?
    /// `CONFIG` values that were active when `diagnostics` was read. `RUNTIME h` belongs to this schedule, not to a later `SET`.
    private(set) var diagnosticsConfig: [String: String]?
    var version: VersionReply?
    /// `Include names and MACs` of the diagnostics report. Off hides each name and MAC value.
    var reportIncludeNames = false
    private var reportRunning = false
    private var reportLink: DiagnosticsReport.Link = .ble
    private var reportFailed = false
    private var reportIncludeNamesAtStart = false
    private var reportSections: [DiagnosticsReport.Section] = []
    private var reportRemaining: [ConsoleCommand] = []
    /// True after a rise of the abnormal reset count: the next idle moment sends `CRASH` once.
    private var crashReadPending = false
    var scanResult: ScanReply?
    /// Reply of the last `REJECTS` command, `nil` before a user read.
    var rejectsResult: RejectsReply?
    /// Reply of the last `ALERTS` command, `nil` before a user read.
    var alertsResult: AlertsReply?
    /// Clear text of the last failed `ALERTS` read (for example `Update the panel firmware`), `nil` after a good read.
    var alertsError: String?
    /// Reply of the last `RECEPTION` command, `nil` before a user read.
    var receptionResult: ReceptionReply?
    /// Result of `CALIB AGE`: when each sensor was last calibrated.
    var calibAgeResult: CalibrationAgeReply?
    /// Reply of the last `CRASH` command, `nil` before a read or after a failed read.
    var crashResult: CrashReply?
    /// Clear text of the last failed `CRASH` read, `nil` after a good read.
    var crashError: String?
    /// True while the confirmation of `Clear crash record` shows.
    var showingClearCrashAlert = false
    /// Last `SELFTEST` result and its verified lines (for the diagnostics report). Cleared on a new run and on a link change.
    var selfTestResult: SelfTestReply?
    private var selfTestLines: [String] = []
    /// The guided setup of one new sensor, `nil` while the assistant is closed.
    var setup: SetupAssistant?
    /// Entries of the assistant view: the MAC under choice, its name and the calibration reference.
    var setupChosen: String?
    var setupName = ""
    var setupReference = 0
    /// RSSI series of the repeated scan; runs only on a user toggle and on the USB link.
    var scanSeries = ScanSeries()
    private var repeatTask: Task<Void, Never>?
    private var saltWatchTask: Task<Void, Never>?
    var panelImage: PanelImage?
    var calibration: CalibrationReply?
    var calibrationReference = 0
    var salt: SaltReply?
    var saltSensor = 0
    /// Watch of the salt test: `HISTORY N 6` every 10 minutes (`HISTORY N` for an older firmware) for at most 8 hours.
    var saltProgress = SaltProgress()
    private(set) var saltWatchSensor = 0
    var saltSelected = true
    /// Result of `SALT N MGCL2`: the second point of the two-point calibration.
    var saltMagnesium: SaltReply?
    /// Text of the field for the voltage that the user measured with a multimeter (mV).
    var batteryMeasuredText = ""
    /// Last `BATTERY CAL <mV>` reply: the panel value, the measured value and the proposal.
    var batteryCal: BatteryCalReply?
    /// Sensors of the wall factor check and its last reply (`FRSI R W`).
    var frsiRoom = 0
    var frsiWall = 1
    var frsi: FrsiReply?
    /// Hour window of the next `FRSI` check and the window of the last request (for the `SKIP` text).
    var frsiHours = ConsoleCommand.frsiDefaultHours
    private(set) var frsiReplyHours = ConsoleCommand.frsiDefaultHours
    var spread: SpreadReply?
    /// Time of the last good read of each part of the calibration report (`exportCalibrationReport`).
    private var calibrationReadLog = CalibrationReadLog()
    var today: [TodayRow]?
    /// Room of the `Today` picker: `nil` is `All` (`TODAY`), 0 to 10 sends `TODAY N`.
    var todayRoom: Int?
    /// Sensor whose row stays after the fallback `TODAY` of a firmware without the argument; `nil` keeps all rows.
    private var todayKeepOnly: Int?
    /// Sensor names of the `SPREAD` proposals that the user ticked.
    var spreadSelection: Set<String> = []
    /// Window of the co-location check in hours (6, 12 or 24); sent with each read and after each applied proposal.
    var spreadHours = ConsoleCommand.spreadMinHours
    /// Window of the last sent `SPREAD`; the result view shows it, not the live picker value.
    private(set) var spreadReplyHours = ConsoleCommand.spreadMinHours
    private var respreadAfterBatch = false
    /// Reply of the last `TAIL` command, `nil` before a user read and after an error.
    var tailResult: TailReply?
    /// Row count of the picker in the `Newest log rows` group (one of `TailReply.rowChoices`).
    var tailRows = 24
    /// Reply of the last `DAYS` command, `nil` before a user read and after an error.
    var daysResult: DaysReply?
    /// Day count of the picker of the daily chart (one of `DaysReply.rowChoices`).
    var daysCount = 31
    /// Source of the daily chart: local card files or the panel over the console.
    var dailySource: DailySource = .card
    var twoPointMessage: String?
    /// Proposal keys that the user selected.
    var calibrationSelection: Set<String> = []
    var archiveFiles: [LogFile] = []
    var archiveSelection: Set<String> = []
    var archiveFolder: URL?
    /// Rows of the daily summary files in `archiveFolder`, read from local files only.
    var dailyFolder: DailyFolder?
    /// Monthly alert statistics from the `events_v1` files in `archiveFolder`, read from local files only.
    var alertStats: AlertStatsResult?
    /// Hourly climate charts: the months with a file in the archive folder, the selected month and its rows.
    var climateMonths: [String] = []
    var climateMonth = ""
    var climateData: ClimateFolder?
    /// Rows of the selected month and the two months before it, for the battery forecast (60 days).
    var climateForecastRows: [ClimateRow] = []
    var archiveSummary: String?
    /// `VERIFY` results of the listed card files, by file name. Cleared by a new `LIST`.
    var archiveChecks: [String: ArchiveCheck] = [:]
    var isCheckingArchive = false
    /// Folder of the running download. A later folder choice does not split the files of one run.
    private var downloadFolder: URL?
    var panelTime: TimeReply?
    var panelOffsetSeconds: Int?
    var lastChimeResult: String?
    var lastPatternResult: String?
    /// Text after `IDENTIFY` (`Panel shows RLCD <XXXX>` or the error text).
    var identifyResult: String?
    var message: String?
    /// User notifications for active alerts.
    var notificationsEnabled = false
    /// Suppresses notifications during `quietHoursWindow` (synced from `lastConfig?.quietHours`, default 22:00–07:00).
    var quietHoursEnabled: Bool = UserDefaults.standard.object(forKey: AppModel.quietHoursEnabledKey) as? Bool ?? true
    private static let quietHoursEnabledKey = "rlcd_quiet_hours_enabled"
    var quietHoursWindow: QuietHoursWindow { lastConfig?.quietHours ?? QuietHoursWindow() }
    var isQuietHoursActive: Bool { quietHoursEnabled && quietHoursWindow.isActive(at: Date()) }
    private var canPostNotifications: Bool { notificationsEnabled && Bundle.main.bundleIdentifier != nil && !isQuietHoursActive }
    /// Detects a panel that stopped to send frames; checked at the 30 s tick.
    private var silenceWatch = SilenceWatch()
    private var wallWatch = WallWatch()
    private var staleWatch = StaleWatch()
    private var windowEventWatch = WindowEventWatch()
    private var windowWatch = WindowWatch()
    private var dryWatch = DryWatch()
    private var driftWatch = DriftWatch()
    private var stuckWatch = StuckWatch()
    private var heatWatch = HeatWatch()
    private var resetWatch = ResetWatch()
    private var receptionWatch = ReceptionWatch()
    /// Posts one calibration age notice for each sensor above `calib_max_age_d` days (default 365, 0 is off), at most once in 30 days (`UserDefaults`).
    private let calibrationAgeWatch = CalibrationAgeWatch(store: UserDefaults.standard)
    private static let silenceNotificationId = "rlcd_panel_silence"
    /// Login item logic; the state comes from `SMAppService` on each refresh.
    private var loginItem = LoginItem(service: MainAppLoginItemService())
    /// View-only snapshot of the service state, read at each window open and after each toggle.
    var loginStatus: LoginItemStatus = .disabled
    var loginError: String?
    /// Wall clock for the age of the last frame. A 30 s tick refreshes it, so the menu bar shows `--` for a silent panel.
    var now = Date()
    /// Peripherals that sent a valid frame or the console service, strongest signal first.
    var discovered = DiscoveryList()
    /// The pinned panel, `nil` without a pin.
    var pinnedPanel: UUID?
    /// Values that the user edited in the config form (key to new text). Keys without an edit are absent.
    var draft: [String: String] = [:]
    /// The running or last batch of the config form.
    var batch: ConfigBatch?
    var batchSummary: String?
    /// Keys that differ from the default, from the last `CONFIG CHANGED` reply; `nil` until it was read.
    var configChanged: [ConfigChangedEntry]?
    /// Filter `Changed only` of the config editor.
    var changedOnly = false
    /// Set by `resetToDefault`: `CONFIG CHANGED` follows the `CONFIG` that ends the batch.
    private var rereadChangedAfterBatch = false
    /// Name typed in the scanner for a scanned MAC; sent with the MAC by `assign(slot:mac:name:)`.
    var scanNames: [String: String] = [:]
    /// MAC of a running scanner assignment: its name entry clears and a new `SCAN` runs after a clean batch.
    private var assigningMac: String?
    var showDiff = false
    /// Parsed backup file that waits for the restore review, with its file name.
    var restore: ConfigBackup.Parsed?
    var restoreFileName: String?
    var showRestore = false
    /// Stored config profiles, sorted by name, and the profile whose diff the review sheet shows.
    var profileList: [ConfigProfile] = ConfigProfileStore(store: UserDefaults.standard).profiles()
    var profileReview: ConfigProfile?
    /// Name typed in the profile field of the config editor.
    var profileName = ""
    var pendingPattern: Int?
    var showingPatternAlert = false
    /// The `Restart panel` confirmation of `DiagnosticsView`.
    var showingRebootAlert = false
    /// Confirmation dialog of `Undo last change` (`CONFIG RESTORE`).
    var showingUndoConfigAlert = false
    /// Result of `CONFIG BACKUP` for the confirmation of `Undo last change`; `nil` before the first read and after a write.
    var undoPreview: UndoPreview?
    private var downloadStats = (saved: 0, failed: 0)
    private var pendingCommand: ConsoleCommand?
    private var queue: [ConsoleCommand] = []
    private var assembler = ReplyAssembler()
    private var timeout: Task<Void, Never>?

    private let pin = PanelPin(store: UserDefaults.standard)
    /// Applied offset proposals that the user can check after the wait of the record (`UserDefaults`).
    let calibrationChecks = CalibrationCheckStore(store: UserDefaults.standard)
    /// Verdict of the last check for each sensor name; a new apply of the sensor clears it.
    var calibrationCheckResults: [String: CalibrationCheckResult] = [:]
    /// Records of the stored applies, read again after each apply and each check.
    var calibrationCheckRecords: [CalibrationCheckRecord] = []
    /// The apply that waits for the end of its batch.
    private var pendingCheckApply: (source: CalibrationCheckRecord.Source, argument: Int, changes: [ConfigChange])?
    /// The check that waits for its reply.
    private var runningCheck: CalibrationCheckRecord?
    let scanner = BluetoothScanner()
    private let serial = SerialLink()
    private let notificationDelegate = NotificationActionDelegate()

    /// Level of `ble_console` from the last `CONFIG` reply (0 until read).
    var consoleLevel: Int { config?.bleConsoleLevel ?? 0 }
    /// Transport rules of the panel from the `HELP` reply of this link; `nil` until read and for a panel without `HELP`.
    var help: HelpReply?
    /// `HELP` and `CONFIG` run once after each new link.
    private var helpLoaded = false

    /// Verdict of the `HELP` rules for a command line on the active link; available without a `HELP` reply.
    func availability(of line: String) -> CommandAvailability {
        HelpReply.availability(help, of: line, onUsb: transport == .usb, bleConsoleLevel: consoleLevel)
    }
    /// Why the active link refuses the command (`USB only`, `Needs ble_console=2`), `nil` when it accepts it.
    func unavailableReason(of line: String) -> String? { availability(of: line).reason }

    var canSet: Bool { consoleConnected && (transport == .usb || consoleLevel == 2) && availability(of: "SET").isAvailable }
    var canTimeSet: Bool { consoleConnected && PanelClock.isTimeSetAllowed(onUsb: transport == .usb, bleConsoleLevel: consoleLevel) && availability(of: "TIME SET").isAvailable }
    var canBeep: Bool { consoleConnected && availability(of: "BEEP").isAvailable }
    var canPattern: Bool { consoleConnected && availability(of: "PATTERN").isAvailable }
    var isIdle: Bool { consoleConnected && pendingCommand == nil && queue.isEmpty && batch == nil }
    /// A discovered peripheral leaves the list after this time without a packet.
    static let discoveryKeepSeconds: TimeInterval = 120
    init() {
        registerNotificationActions()
        Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(30))
                self?.now = Date()
                self?.checkSilence()
                self?.discovered.prune(olderThan: Self.discoveryKeepSeconds, at: Date())
            }
        }
        pinnedPanel = pin.pinned
        scanner.pin = pin
        scanner.delegate = self
        scanner.onPeripheral = { [weak self] id, name, r in
            self?.discovered.record(id: id, name: name, rssi: r, at: Date())
        }
        serial.delegate = self
        chartRows = logStore.log.downsampled(maxRows: 400)
        NotificationCenter.default.addObserver(forName: NSApplication.willTerminateNotification, object: nil, queue: .main) { [logStore] _ in
            logStore.flush()
        }
        scanner.onBluetoothState = { [weak self] in self?.bluetoothState = $0 }
        scanner.onConsoleAvailable = { [weak self] in self?.consoleAvailable = $0 }
        if let initial = Self.loadInitialConfig() {
            config = initial
            lastConfig = initial
        }
        scanner.onFrame = { [weak self] f, r in
            guard let self else { return }
            let prev = self.frame
            let merged = TelemetryFrame.merge(current: prev, incoming: f)
            self.frame = merged
            self.frameDate = Date()
            self.now = Date()
            self.rssi = r
            if self.historyStore.record(f) { self.historyRevision += 1 }
            if f.page == 0 && self.logStore.record(f) { self.chartRows = self.logStore.log.downsampled(maxRows: 400) }
            self.publishWidgetSnapshot(merged)
            self.checkAlertNotifications(previous: prev, current: f)
            self.checkWallNotifications()
            self.checkStaleNotifications(incoming: f)
            if self.silenceWatch.onFrame() == .back, Bundle.main.bundleIdentifier != nil {
                UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.silenceNotificationId])
            }
        }
    }

    /// Writes the desktop widget snapshot to the app group after a telemetry frame and asks WidgetKit for a
    /// reload. An unchanged snapshot is written at most once a minute. Without the app group entitlement the
    /// sandboxed widget cannot read the file and shows `--`.
    private func publishWidgetSnapshot(_ merged: TelemetryFrame) {
        guard let store = widgetStore else { return }
        var snapshot = WidgetSnapshot.build(frame: merged, config: config, at: Date(), forecast: widgetForecast, calibrationDue: widgetCalibrationDue)
        // Before the first calculation of this run, keep the forecast of the last written snapshot.
        if !widgetForecastCalculated { snapshot = snapshot.replacingForecast(store.read()?.batteryForecast) }
        // Same for the calibration due line: keep the stored one until a `CALIB AGE` reply of this run.
        if !widgetCalibrationCalculated { snapshot = snapshot.replacingCalibrationDue(store.read()?.calibrationDue) }
        if snapshot.isRedundant(after: lastWidgetSnapshot) { return }
        let kind = Self.widgetKind
        // The snapshot counts as written only after the write succeeded, so a failed write is tried again with the next frame.
        widgetQueue.async { [weak self] in
            do { try store.write(snapshot) } catch { return }
            WidgetCenter.shared.reloadTimelines(ofKind: kind)
            Task { @MainActor in self?.lastWidgetSnapshot = snapshot }
        }
    }

    /// Kind of the widget in `RlcdWidget.swift` (`RoomsWidget.kind`).
    private static let widgetKind = "RlcdRoomsWidget"
    // No store for an unbundled `swift run` build: WidgetKit and the group container need a bundle.
    @ObservationIgnored private let widgetStore = Bundle.main.bundleIdentifier != nil ? WidgetSnapshotStore.appGroupStore() : nil
    @ObservationIgnored private let widgetQueue = DispatchQueue(label: "rlcd.widget-snapshot")
    @ObservationIgnored private var lastWidgetSnapshot: WidgetSnapshot?
    /// Earliest battery forecast of the last calculation; the widget snapshot carries it.
    @ObservationIgnored private var widgetForecast: (sensor: Int, date: Date)?
    @ObservationIgnored private var widgetForecastCalculated = false
    /// Oldest due sensor of the last `CALIB AGE` reply; the widget snapshot carries it.
    @ObservationIgnored private var widgetCalibrationDue: WidgetCalibrationDue?
    @ObservationIgnored private var widgetCalibrationCalculated = false

    /// Stores the oldest due sensor of `reply` (none for limit 0) and writes it to the widget snapshot. A failed read keeps the old entry.
    private func updateWidgetCalibration(_ reply: CalibrationAgeReply) {
        widgetCalibrationCalculated = true
        widgetCalibrationDue = WidgetCalibrationDue.oldest(rows: reply.rows, limitDays: lastConfig?.calibMaxAgeDays ?? CalibrationAgeRow.warnAboveDays, config: lastConfig ?? config, at: Date())
        if let frame { publishWidgetSnapshot(frame) }
    }

    /// Calculates the earliest forecast of `rows` and writes it to the widget snapshot (the line needs a frame to publish).
    private func updateWidgetForecast(rows: [ClimateRow]) {
        widgetForecastCalculated = true
        widgetForecast = BatteryForecast.earliest(rows: rows, limitPct: BatteryForecast.limitPct(config: config))
        if let frame { publishWidgetSnapshot(frame) }
    }

    private func checkSilence() {
        guard silenceWatch.check() == .silent, canPostNotifications else { return }
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm"
        let since = silenceWatch.lastFrameAt.map { formatter.string(from: $0) } ?? "--:--"
        let content = UNMutableNotificationContent()
        content.title = "RLCD Panel Alert"
        content.body = "Panel silent since \(since)"
        content.sound = .default
        let req = UNNotificationRequest(identifier: Self.silenceNotificationId, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(req)
    }

    /// Asks for a target file in a save panel and writes the CSV text there.
    func exportCsv(name: String, text: String) {
        let panel = NSSavePanel()
        panel.nameFieldStringValue = name
        panel.allowedContentTypes = [.commaSeparatedText]
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            try text.write(to: url, atomically: true, encoding: .utf8)
            message = "Exported \(url.lastPathComponent)"
        } catch {
            message = "Export failed: \(error.localizedDescription)"
        }
    }

    /// Saves the last panel image as a PNG file. Sends no console command.
    func exportPanelPng() {
        guard let image = panelImage else { return }
        guard let data = image.pngData() else { message = "PNG export failed: encoder error"; return }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMdd_HHmmss"
        let panel = NSSavePanel()
        panel.nameFieldStringValue = "panel_\(formatter.string(from: Date())).png"
        panel.allowedContentTypes = [.png]
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            try data.write(to: url, options: .atomic)
            message = "PNG saved: \(url.lastPathComponent)"
        } catch {
            message = "PNG export failed: \(error.localizedDescription)"
        }
    }

    /// Enables or disables quiet hours suppression for macOS alert notifications.
    func setQuietHoursEnabled(_ enabled: Bool) {
        quietHoursEnabled = enabled
        UserDefaults.standard.set(enabled, forKey: Self.quietHoursEnabledKey)
    }

    /// Enables or disables macOS alert notifications.
    func toggleNotifications(_ enabled: Bool) {
        if enabled {
            guard Bundle.main.bundleIdentifier != nil else {
                notificationsEnabled = false
                message = "Notifications require running from RLCD Companion.app"
                return
            }
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { [weak self] granted, _ in
                Task { @MainActor in
                    self?.notificationsEnabled = granted
                }
            }
        } else {
            notificationsEnabled = false
            // A loss that began while notifications were off must not stay latched.
            staleWatch = StaleWatch()
        }
    }

    /// Feeds `WallWatch` with the wall humidity of each tile and posts one notification for each rise.
    /// Without enabled notifications `WallWatch` stays untouched, so a rise does not use the 6 hour window.
    private func checkWallNotifications() {
        guard canPostNotifications else { return }
        for tile in 0..<WallWatch.tileCount {
            guard case .notify(let t, let value)? = wallWatch.update(tile: tile, rh: wallRh(forTile: tile)) else { continue }
            let name = config?.name(forSlot: t) ?? (t == 0 ? "Onboard" : "Slot \(t)")
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = "\(name): wall \(Int(value.rounded()))%"
            content.sound = .default
            let req = UNNotificationRequest(identifier: "rlcd_panel_wall_\(t)", content: content, trigger: nil)
            UNUserNotificationCenter.current().add(req)
        }
    }

    /// Feeds `StaleWatch` with the valid bit of each tile of the incoming frame and posts one notification for each loss.
    /// Only the tiles of the incoming page count: the merged frame keeps the tiles of the other page.
    /// Without enabled notifications `StaleWatch` stays untouched.
    private func checkStaleNotifications(incoming: TelemetryFrame) {
        guard canPostNotifications else { return }
        for (i, incomingTile) in incoming.tiles.enumerated() {
            let tile = incoming.page * TelemetryFrame.tileCount + i
            guard tile < StaleWatch.tileCount else { continue }
            let valid = incomingTile.temperatureC != nil
            let identifier: String
            switch staleWatch.update(tile: tile, valid: valid) {
            case .lost(let t)?:
                identifier = "rlcd_panel_stale_\(t)"
                let name = config?.name(forSlot: t) ?? (t == 0 ? "Onboard" : "Slot \(t)")
                let content = UNMutableNotificationContent()
                content.title = "RLCD Panel Alert"
                content.body = "\(name): no data for \(Int(StaleWatch.lostAfter / 60)) min"
                content.sound = .default
                UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: identifier, content: content, trigger: nil))
            case .back(let t)?:
                UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["rlcd_panel_stale_\(t)"])
            case nil:
                continue
            }
        }
    }

    /// Posts one notification for each new open window event of the event list. `WindowEventWatch` runs on each list,
    /// so a list read while notifications are off does not repeat later.
    private func checkWindowNotifications(_ rows: [EventRow]) {
        let tiles = windowEventWatch.newOpenTiles(rows)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = "Window open in \(EventText.roomName(tile: tile, config: lastConfig))"
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_window_\(tile)", content: content, trigger: nil))
        }
    }

    /// Feeds `WindowWatch` with the `window=` mask of each `STATUS` reply and posts one notification for each rising bit.
    /// `WindowWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    /// The identifier equals the one of `checkWindowNotifications`, so both paths replace each other for one window.
    private func checkWindowLatchNotifications(_ latch: LatchMetrics?) {
        let tiles = windowWatch.update(mask: latch?.window)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = WindowWatch.notificationBody(tile: tile, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_window_\(tile)", content: content, trigger: nil))
        }
    }

    /// Feeds `DryWatch` with the `dry=` mask of each `STATUS` reply and posts one notification for each rising bit.
    /// `DryWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    private func checkDryNotifications(_ latch: LatchMetrics?) {
        let tiles = dryWatch.update(mask: latch?.dry)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = DryWatch.notificationBody(tile: tile, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_dry_\(tile)", content: content, trigger: nil))
        }
    }

    /// Feeds `DriftWatch` with the `drift=` mask of each `STATUS` reply and posts one notification for each rising bit.
    /// `DriftWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    private func checkDriftNotifications(_ latch: LatchMetrics?) {
        let tiles = driftWatch.update(mask: latch?.drift)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = DriftWatch.notificationBody(tile: tile, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_drift_\(tile)", content: content, trigger: nil))
        }
    }

    /// Posts one notification for each sensor with a reading and a calibration older than `calib_max_age_d` days (default 365, 0 is off), then none for 30 days.
    /// The watch stores the notice date, so it runs on each reply and a read while notifications are off uses no notice.
    private func checkCalibrationAgeNotifications(_ reply: CalibrationAgeReply) {
        guard canPostNotifications else { return }
        for sensor in calibrationAgeWatch.due(reply: reply, status: status?.sensors, limitDays: lastConfig?.calibMaxAgeDays ?? CalibrationAgeRow.warnAboveDays) {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Calibration"
            content.body = CalibrationAgeWatch.notificationBody(sensor: sensor, days: reply.rows[sensor].days ?? 0, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_calib_age_\(sensor)", content: content, trigger: nil))
        }
    }

    /// Feeds `HeatWatch` with the `heat=` mask of each `STATUS` reply and posts one notification for each rising bit.
    /// `HeatWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    private func checkHeatNotifications(_ latch: LatchMetrics?) {
        let tiles = heatWatch.update(mask: latch?.heat)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = HeatWatch.notificationBody(tile: tile, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_heat_\(tile)", content: content, trigger: nil))
        }
    }

    /// Feeds `ResetWatch` with the `RESET` line of each `STATUS` reply and posts one notification when the abnormal count rose.
    /// `ResetWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    private func checkResetNotification(_ reset: ResetMetrics?) {
        let body = resetWatch.update(reset: reset)
        guard let body else { return }
        // A rise of the abnormal reset count asks for the crash summary, also while notifications are off.
        if availability(of: "CRASH").isAvailable { crashReadPending = true }
        guard canPostNotifications else { return }
        let content = UNMutableNotificationContent()
        content.title = "RLCD Panel Alert"
        content.body = body
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_reset", content: content, trigger: nil))
    }

    /// Sends the `CRASH` read that a reset notice asked for, once, when no report, batch or other command waits.
    /// A report run or a batch replaces the queue, so the read waits for the next reply after they end.
    private func startPendingCrashRead() {
        guard crashReadPending, batch == nil, !reportRunning, queue.isEmpty else { return }
        crashReadPending = false
        queue = [.crash]
    }

    /// Feeds `StuckWatch` with the `stuck=` mask of each `STATUS` reply and posts one notification for each rising bit.
    private func checkStuckNotifications(_ latch: LatchMetrics?) {
        let tiles = stuckWatch.update(mask: latch?.stuck)
        guard canPostNotifications else { return }
        for tile in tiles {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = StuckWatch.notificationBody(tile: tile, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_stuck_\(tile)", content: content, trigger: nil))
        }
    }

    /// Feeds `ReceptionWatch` with the `rxlow=` mask of each `STATUS` reply and posts one notification for each rising slot.
    /// `ReceptionWatch` runs on each reply, so a rise read while notifications are off does not repeat later.
    private func checkReceptionNotifications(_ latch: LatchMetrics?) {
        let slots = receptionWatch.update(mask: latch?.receptionLow)
        guard canPostNotifications else { return }
        for slot in slots {
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = ReceptionWatch.notificationBody(slot: slot, config: lastConfig)
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "rlcd_panel_reception_\(slot)", content: content, trigger: nil))
        }
    }

    private func checkAlertNotifications(previous: TelemetryFrame?, current: TelemetryFrame) {
        guard canPostNotifications else { return }
        let rising = AlertTransitions.risingAlerts(previous: previous, current: current)
        guard rising.rawValue != 0 else { return }
        let actionBits = AlertNotificationPlan.actionBits(rising: rising)
        for bit in 0..<8 {
            let mask = AlertMask(rawValue: UInt8(1 << bit))
            guard rising.contains(mask), let name = mask.names.first else { continue }
            let content = UNMutableNotificationContent()
            content.title = "RLCD Panel Alert"
            content.body = "Alert raised: \(name)"
            content.sound = .default
            let hasAction = actionBits.contains(bit)
            if hasAction { content.categoryIdentifier = AlertNotificationPlan.categoryIdentifier }
            // A fixed identifier lets a new rising edge of the same bit replace the older banner.
            let identifier = hasAction ? AlertNotificationPlan.identifier(bit: bit) : UUID().uuidString
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: identifier, content: content, trigger: nil))
        }
    }

    /// Registers the category `rlcd_alert` with the action `Acknowledge` and takes the notification responses.
    func registerNotificationActions() {
        guard Bundle.main.bundleIdentifier != nil else { return }
        let action = UNNotificationAction(identifier: AlertNotificationPlan.acknowledgeActionIdentifier, title: "Acknowledge", options: [])
        let category = UNNotificationCategory(identifier: AlertNotificationPlan.categoryIdentifier, actions: [action], intentIdentifiers: [], options: [])
        let center = UNUserNotificationCenter.current()
        center.setNotificationCategories([category])
        center.delegate = notificationDelegate
        notificationDelegate.onAcknowledge = { [weak self] bit in self?.acknowledgeFromNotification(bit: bit) }
    }

    /// Sends `ACK <bit>` when the link is up and the model is idle; else posts `Panel not connected`.
    private func acknowledgeFromNotification(bit: Int) {
        if isIdle {
            acknowledge(bit: bit)
            return
        }
        let content = UNMutableNotificationContent()
        content.title = "RLCD Panel Alert"
        content.body = "Panel not connected"
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }

    /// Outdoor tile of the ventilation advice from `outdoor_slot` of the cached `CONFIG` reply; `nil` for a stale frame,
    /// a missing config, `outdoor_slot` 0 and an invalid tile. Reads only the frame; sends no console command.
    var ventilationOutdoorTile: TelemetryTile? {
        VentilationAdvice.outdoorTile(frame: frame, frameDate: frameDate, config: lastConfig, now: now)
    }

    /// Advice for the indoor tile `index`; `nil` for the outdoor tile itself and for an invalid indoor tile.
    func ventilationAdvice(forTile index: Int) -> VentilationAdvice? {
        VentilationAdvice.advice(forTile: index, frame: frame, frameDate: frameDate, config: lastConfig, now: now)
    }

    /// `Wall <N>%` for the indoor tile `index`; `nil` without `wall_frsi_pct`, without a fresh outdoor tile or for a stale frame.
    func wallText(forTile index: Int) -> String? {
        guard let frame, frame.tiles.indices.contains(index),
              let outdoor = VentilationAdvice.outdoorTile(frame: frame, frameDate: frameDate, config: lastConfig, now: now) else { return nil }
        return VentilationAdvice.wallText(tile: frame.tiles[index], index: index, outdoor: outdoor, config: lastConfig)
    }

    /// Wall humidity of the indoor tile `index` with the freshness rules of `wallText`.
    private func wallRh(forTile index: Int) -> Double? {
        guard let frame, frame.tiles.indices.contains(index),
              let outdoor = VentilationAdvice.outdoorTile(frame: frame, frameDate: frameDate, config: lastConfig, now: Date()) else { return nil }
        return VentilationAdvice.wallRh(tile: frame.tiles[index], index: index, outdoor: outdoor, config: lastConfig)
    }

    /// Count of hours above mold_alert_limit_rh in the last 24 hours for a given sensor (0..5).
    func moldHours(forSensor sensor: Int) -> Int? {
        guard let limitStr = config?.values["mold_alert_limit_rh"], let limit = Double(limitStr) else { return nil }
        let sensorRows = history.filter { $0.sensor == sensor }
        guard !sensorRows.isEmpty else { return nil }
        return sensorRows.filter { ($0.humidityPct ?? 0) > limit }.count
    }

    /// Starts the BLE console connection. The user presses the button; the scan alone never connects.
    func connectConsole() {
        if transport == .bluetooth { scanner.setConsoleWanted(true) } else if let e = serial.open() { consoleState = e }
    }

    /// Pins one panel. The app then shows only its frames and connects the console only to it.
    func pinPanel(_ id: UUID) {
        pin.pin(id)
        pinnedPanel = id
        if transport == .bluetooth { disconnectConsole() }
        discovered.keepOnly(id)
        clearPanelData() // the data may come from another panel
    }

    /// "Forget panel": clears the pin. The app then behaves as without a pin.
    func forgetPanel() {
        pin.clear()
        pinnedPanel = nil
        if transport == .bluetooth { disconnectConsole() }
        clearPanelData()
    }

    private func clearPanelData() {
        consoleAvailable = false
        frame = nil
        frameDate = nil
        rssi = nil
        status = nil
        history = []
        week = []
        events = []
        jumpAdviceApplied = false
        recentEvents = .empty
        windowEventWatch = WindowEventWatch() // the next list of a panel is a new baseline
        windowWatch = WindowWatch()
        dryWatch = DryWatch()
        driftWatch = DriftWatch()
        stuckWatch = StuckWatch()
        heatWatch = HeatWatch()
        resetWatch = ResetWatch()
        receptionWatch = ReceptionWatch()
        config = nil
        help = nil; helpLoaded = false
        lastConfig = nil // names and unit belong to the old panel
        diagnostics = nil
        diagnosticsConfig = nil
        version = nil
        spread = nil; salt = nil; saltMagnesium = nil; batteryCal = nil // the results belong to the old panel; the report must not mix them
        scanResult = nil; panelImage = nil; configChanged = nil; undoPreview = nil; rejectsResult = nil; alertsResult = nil; alertsError = nil; receptionResult = nil; calibAgeResult = nil; crashResult = nil; crashError = nil; crashReadPending = false; tailResult = nil; daysResult = nil; today = nil; selfTestResult = nil; selfTestLines = []
        calibration = nil
        clearArchive()
        panelTime = nil
        panelOffsetSeconds = nil
        lastChimeResult = nil
        lastPatternResult = nil
        identifyResult = nil
    }

    private func clearArchive() {
        archiveFiles = []
        archiveSelection = []
        archiveSummary = nil
    }

    func disconnectConsole() {
        stopRepeatScan(.user)
        stopSaltWatch(.user)
        scanResult = nil; panelImage = nil; configChanged = nil; undoPreview = nil; rejectsResult = nil; alertsResult = nil; alertsError = nil; receptionResult = nil; calibAgeResult = nil; crashResult = nil; crashError = nil; crashReadPending = false; tailResult = nil; daysResult = nil; today = nil; selfTestResult = nil; selfTestLines = []
        calibration = nil
        clearArchive()
        panelTime = nil
        panelOffsetSeconds = nil
        lastChimeResult = nil
        lastPatternResult = nil
        identifyResult = nil
        resetLink()
        consoleConnected = false
        consoleState = "Console not connected"
    }

    func selectTransport(_ t: Transport) {
        stopRepeatScan(.user)
        stopSaltWatch(.user)
        scanResult = nil; panelImage = nil; configChanged = nil; undoPreview = nil; rejectsResult = nil; alertsResult = nil; alertsError = nil; receptionResult = nil; calibAgeResult = nil; crashResult = nil; crashError = nil; crashReadPending = false; tailResult = nil; daysResult = nil; today = nil; selfTestResult = nil; selfTestLines = []
        calibration = nil
        clearArchive()
        transport = t
        resetLink()
        consoleConnected = false
        consoleState = "Console not connected"
    }

    private func resetLink() {
        scanner.setConsoleWanted(false)
        serial.close()
        config = nil // the ble_console level of the old link must not gate SET on the new link
        help = nil; helpLoaded = false // the rules belong to the old link
        status = nil // the sensor list of the old panel must not feed the slot choice
        draft = [:] // edits belong to the panel that was read
        alertLimitEdits = [:]
        alertLimitsBatchRunning = false
        setup?.linkLost("link changed")
        assembler.reset()
        abandonCommands()
    }

    /// Drops the running command, the queue, the half-received reply and the timeout of the old link.
    private func abandonCommands() {
        failReport(reason: "link lost", pending: pendingCommand)
        if transport == .bluetooth { scanner.commandDidFinish() }
        timeout?.cancel()
        timeout = nil
        if case .dump = pendingCommand { downloadFolder = nil; archiveSummary = "Download stopped, saved \(downloadStats.saved), failed \(downloadStats.failed)" }
        if case let .verify(name) = pendingCommand { archiveChecks[name] = .failed("link lost") }
        if isCheckingArchive { isCheckingArchive = false; archiveSummary = "Check stopped (link lost), \(checkedArchiveFiles) of \(archiveFiles.count) file(s) checked" }
        pendingCommand = nil
        queue.removeAll()
        assembler.reset()
        endCheck(unavailable: "No reply (link lost)")
        endBatchAfterLoss()
    }

    /// A lost link, a timeout or a reset ends a running batch, so the form unlocks.
    private func endBatchAfterLoss() {
        if setup?.pending != nil { setup?.linkLost("no reply") } // an idle assistant survives an unrelated timeout
        rereadChangedAfterBatch = false
        guard let b = batch else { return }
        batchSummary = b.summary + " (no reply)"
        batch = nil
        storeCalibrationCheck(applied: b) // the SET commands that ran already changed the panel
        assigningMac = nil
        clearCalibration()
    }

    /// Sends the four read commands one after the other. Runs only on the user's button press.
    func refresh() {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty else { return }
        message = nil
        recentEvents = .empty // a failed read must not leave the lines of an older reply
        queue = [.config, .status, .history, .events, .week, .eventsNewest(RecentEvents.count)] // CONFIG first: `diagnosticsConfig` takes the values that the STATUS read ran with
        sendNext()
    }

    /// Reads the newest 5 events for the menu bar (`EVENTS 5`, USB and BLE). Runs only on the user's menu item.
    func readRecentEvents() {
        guard isIdle else { return }
        message = nil
        queue = [.eventsNewest(RecentEvents.count)]
        sendNext()
    }

    /// Reads the login item state from the service. The window calls it when it opens.
    func refreshLoginItem() {
        loginItem.clearError()
        loginStatus = loginItem.status
        loginError = loginItem.errorText
    }

    func setOpenAtLogin(_ on: Bool) {
        loginItem.setEnabled(on)
        loginStatus = loginItem.status
        loginError = loginItem.errorText
    }

    func openLoginItemSettings() { loginItem.openSystemSettings() }

    /// Sends `STATUS`, `VERSION` and `TIME` for the diagnostics panel. Runs only on the user's button press.
    func refreshDiagnostics() {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil, runningCheck == nil else { return }
        message = nil
        diagnostics = nil // a failed reply must not leave values of an older reply
        diagnosticsConfig = nil
        version = nil
        panelTime = nil
        panelOffsetSeconds = nil
        recentEvents = .empty // a failed read must not leave the lines of an older reply
        queue = [.config] + diagnosticsRefreshCommands + [.time, .eventsNewest(RecentEvents.count), .calibAge] // CONFIG first, see `diagnosticsConfig`; CALIB AGE last, older firmware answers ERR UNKNOWN
        sendNext()
    }

    var canCopyReport: Bool { consoleConnected && isIdle && !reportRunning }

    /// Sends `VERSION`, `STATUS`, `CONFIG`, `EVENTS` and `REJECTS` one after the other and puts the report on the
    /// pasteboard. Runs only on the user's button press.
    func copyReport() {
        guard canCopyReport else { message = "Wait for the running command"; return }
        message = nil
        reportSections = []
        reportRemaining = DiagnosticsReport.commands
        reportRunning = true
        reportFailed = false
        reportIncludeNamesAtStart = reportIncludeNames
        reportLink = transport == .usb ? .usb : .ble
        queue = [reportRemaining.removeFirst()]
        sendNext()
        if pendingCommand == nil { failReport(reason: "send failed", pending: nil) } // a failed send abandoned the command
    }

    private func recordReport(_ cmd: ConsoleCommand, _ reply: ConsoleReply) {
        guard reportRunning, let name = cmd.line, DiagnosticsReport.commands.contains(cmd) else { return }
        if case .frame = reply {} else { reportFailed = true }
        let result: Result<[String], DiagnosticsReport.Failure>
        switch reply {
        case let .frame(lines): result = .success(lines)
        case let .status(text): result = .failure(.init(reason: text))
        case let .corrupt(e):
            // `malformedCrcLine` holds a raw device line, so the report names only the error case.
            if case .badCrc = e { result = .failure(.init(reason: "reply rejected: bad CRC-32")) }
            else { result = .failure(.init(reason: "reply rejected: malformed reply")) }
        case .file: result = .failure(.init(reason: "unexpected file reply"))
        }
        reportSections.append(.init(command: name, result: result))
    }

    /// Queues the next report command, or copies the report after the last one.
    private func advanceReport() {
        guard reportRunning else { return }
        if reportRemaining.isEmpty { finishReport() } else { queue = [reportRemaining.removeFirst()] }
    }

    /// A timeout or a lost link ends the report. The running and the unsent commands get an `ERROR` line.
    private func failReport(reason: String, pending: ConsoleCommand?) {
        guard reportRunning else { return }
        reportFailed = true
        let open = ([pending].compactMap { $0 } + reportRemaining).filter { DiagnosticsReport.commands.contains($0) }
        for cmd in open { if let name = cmd.line { reportSections.append(.init(command: name, result: .failure(.init(reason: reason)))) } }
        reportRemaining = []
        finishReport()
    }

    private func finishReport() {
        reportRunning = false
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "dev"
        let text = DiagnosticsReport.build(
            appVersion: version, link: reportLink,
            includeNames: reportIncludeNamesAtStart,
            sections: reportSections + (selfTestResult == nil ? [] : [.init(command: ConsoleCommand.selfTest.line ?? "SELFTEST", result: .success(selfTestLines))]),
            reception: receptionResult,
            calibrationAge: calibAgeResult,
            crash: crashResult)
        reportSections = []
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
        message = reportFailed ? "Report copied (incomplete)" : "Report copied to the clipboard"
    }

    /// Synchronizes the panel clock with Mac time by sending `TIME SET <date>` followed by `TIME`.
    func syncClock() {
        guard canTimeSet else { message = "TIME SET needs ble_console=2 or the USB serial link"; return }
        guard isIdle else { message = "Wait for the running command"; return }
        message = nil
        queue = [.timeSet(Date()), .time]
        sendNext()
    }

    /// Reads the panel clock.
    func readTime() {
        guard isIdle else { return }
        message = nil
        queue = [.time]
        sendNext()
    }

    /// Plays a test chime (alert bit 0..7).
    func beep(_ bit: Int) {
        guard isIdle else { return }
        message = nil
        lastChimeResult = nil
        queue = [.beep(bit)]
        sendNext()
    }

    /// Displays a test pattern (0..2) on the panel.
    func pattern(_ n: Int) {
        guard isIdle else { return }
        message = nil
        lastPatternResult = nil
        identifyResult = nil
        queue = [.pattern(n)]
        sendNext()
    }

    /// Sets the mute flag of the panel, then reads `STATUS` again so the toggle follows the panel state.
    /// Runs only on the user's toggle. The firmware answers `ERR READ_ONLY` on BLE with `ble_console` 1.
    func setMute(_ on: Bool) {
        guard isIdle else { return }
        message = nil
        queue = [.mute(on), .status]
        sendNext()
    }

    /// Mutes the chime for `minutes` (`SNOOZE M`, 0 ends it), then reads `STATUS` again so the text follows the panel.
    /// Runs only on the user's menu item.
    func snooze(minutes: Int) {
        guard isIdle, ConsoleCommand.snooze(minutes).line != nil else { return }
        message = nil
        queue = [.snooze(minutes), .status]
        sendNext()
    }

    /// Stops the chime reminder of one active alert (`ACK N`), then reads `STATUS` again so the row follows the panel.
    /// Runs only on the user's button. The firmware answers `ERR NOT_ACTIVE` for an alert that is off and `ERR READ_ONLY` on BLE with `ble_console` 1.
    func acknowledge(bit: Int) {
        guard isIdle, ConsoleCommand.ack(bit).line != nil else { return }
        message = nil
        queue = [.ack(bit), .status]
        sendNext()
    }

    /// Stops the chime reminder of each active alert (`ACK ALL`), then reads `STATUS` again so the rows follow the panel.
    /// Runs only on the user's button.
    func acknowledgeAll() {
        guard isIdle else { return }
        message = nil
        queue = [.ackAll, .status]
        sendNext()
    }

    /// Shows the identify screen on the connected panel (`IDENTIFY`). Runs only on the user's button.
    func identifyPanel() {
        guard isIdle else { return }
        message = nil
        identifyResult = nil
        queue = [.identify]
        sendNext()
    }

    var canReadCrash: Bool { consoleConnected && isIdle && availability(of: "CRASH").isAvailable }
    var canClearCrash: Bool { consoleConnected && isIdle && canSet && availability(of: "CRASH CLEAR").isAvailable }

    /// Reads the crash summary (`CRASH`). Runs only on the user's button press and after a reset notice.
    func readCrash() {
        guard canReadCrash else { message = "Wait for the running command"; return }
        message = nil
        crashResult = nil
        crashError = nil
        queue = [.crash]
        sendNext()
    }

    /// Erases the crash record (`CRASH CLEAR`), then reads `CRASH` so the view follows the panel.
    /// Runs only after the confirmation of the user.
    func clearCrash() {
        guard canClearCrash else { message = "Clear crash record is not available"; return }
        message = nil
        queue = [.crashClear, .crash]
        sendNext()
    }

    /// Restarts the panel (`REBOOT`). Runs only after the confirmation of the user and on USB. The panel answers `OK REBOOT`
    /// and restarts, so no `STATUS` follows: the serial link drops and returns with the new boot.
    func restartPanel() {
        guard isIdle, canSet else { return }
        guard SlotAssignment.rebootAllowed(onUsb: transport == .usb) else { message = ConsoleCommand.rebootMessage("ERR NOT_OVER_BLE"); return }
        message = nil
        queue = [.reboot]
        sendNext()
    }

    /// Undoes the last `config.ini` write (`CONFIG RESTORE`), then reads `CONFIG` again so the form follows the panel.
    /// Runs only after the confirmation of the user. The texts of the replies come from `configRestoreMessage`.
    /// The `CONFIG` reply that follows drops unsaved edits, so the undo waits until none exist.
    var canUndoConfigChange: Bool {
        canSet && isIdle && draft.isEmpty && alertLimitEdits.isEmpty
    }

    /// The undo button is off while the last `CONFIG BACKUP` showed that the undo changes nothing.
    var undoPreviewAllowsUndo: Bool { undoPreview != .nothingToUndo }

    /// Reads `CONFIG BACKUP` and opens the confirmation with the keys that the undo changes.
    /// `ERR BAD_ARG` or an unknown command (an older firmware) opens the confirmation with the old text.
    func requestUndoConfirmation() {
        guard canUndoConfigChange else { return }
        message = nil
        queue = [.configBackup]
        sendNext()
    }

    func undoLastConfigChange() {
        guard canUndoConfigChange else { message = "Save or discard the edits first"; return }
        message = nil
        undoPreview = nil // the undo swaps the files, so the next preview is a new read
        closeRestore() // a loaded backup review compares against the values before the undo
        // An ERR reply flushes the queue, so no CONFIG read follows a failed restore.
        queue = [.configRestore, .config]
        sendNext()
    }

    /// Sensors of the calibration pickers: 0 to 5 and each slot 6 to 10 with a reading.
    var calibrationSensors: [Int] { CalibrationSensors.selectable(status: status?.sensors) }

    /// Slots with a reading (`STATUS` state other than `EMPTY`) and without a fixed MAC (`CONFIG`): `SLOT CLEAR` accepts them.
    var freeableSlots: [Int] {
        guard let sensors = status?.sensors, let config else { return [] } // without CONFIG a fixed MAC is unknown
        return sensors.compactMap { sensor in
            guard SlotAssignment.slots.contains(sensor.index), sensor.state != "EMPTY",
                  (config.values["slot\(sensor.index)_mac"] ?? "").isEmpty else { return nil }
            return sensor.index
        }
    }

    /// Frees one registry slot (`SLOT CLEAR N`), then reads `STATUS` again so the tile list follows the panel.
    /// Runs only on the user's button. The firmware answers `ERR FIXED_MAC` for a slot with a fixed MAC and `ERR READ_ONLY` on BLE with `ble_console` 1.
    func clearSlot(_ slot: Int) {
        guard isIdle, canSet else { return }
        guard ConsoleCommand.slotClear(slot).line != nil else { message = "Slot not valid"; return }
        message = nil
        scanResult = nil // the slot column of the old scan is stale now
        rejectsResult = nil; receptionResult = nil // the rows describe the state before the change
        queue = [.slotClear(slot), .status]
        sendNext()
    }

    /// Swaps the data of two registry slots (`SLOT SWAP A B`), then reads `STATUS` again. Runs only on the user's menu.
    /// The firmware answers `ERR FIXED_MAC`, `ERR SLOT_OFF` and `ERR READ_ONLY` (BLE with `ble_console` 1); the texts come from `slotSwapMessage`.
    func swapSlots(_ a: Int, _ b: Int) {
        guard isIdle, canSet else { return }
        guard a != b, ConsoleCommand.slotSwap(a, b).line != nil else { message = "Slot not valid"; return }
        message = nil
        scanResult = nil
        rejectsResult = nil; receptionResult = nil
        queue = [.slotSwap(a, b), .status]
        sendNext()
    }

    /// Replaces the sensor of a slot (`SLOT REPLACE N MAC`), then reads `STATUS` and `CONFIG` again (the fixed MAC and the
    /// offsets changed). Runs only after the user confirmed the dialog of `ScannerView`. The firmware answers
    /// `ERR DUPLICATE_MAC`, `ERR NO_CARD`, `ERR WRITE_FAILED`, `ERR TOO_LARGE` and `ERR READ_ONLY` (BLE with `ble_console` 1); the texts come from `slotReplaceMessage`.
    func replaceSlot(_ slot: Int, mac: String) {
        guard isIdle, canSet else { return }
        guard SlotAssignment.replaceSlots(mac: mac, status: status, config: config).contains(slot),
              ConsoleCommand.slotReplace(slot, mac).line != nil else { message = "Slot or MAC not valid"; return }
        message = nil
        scanResult = nil
        rejectsResult = nil; receptionResult = nil
        queue = [.slotReplace(slot, mac), .status, .config]
        sendNext()
    }

    /// Adopts the nearest rejected sensor into a slot (`SLOT ADOPT N`), then reads `STATUS` and `CONFIG` again (the fixed MAC and
    /// the offsets changed). Runs only after the user confirmed the dialog of `ScannerView`, and only when `HELP` lists the command.
    /// The firmware answers `ERR NO_CANDIDATE` and `ERR AMBIGUOUS` before the card mount; the texts come from `slotAdoptMessage`.
    func adoptNearest(_ slot: Int) {
        guard isIdle, canSet, SlotAdopt.isListed(help) else { return }
        guard let line = ConsoleCommand.slotAdopt(slot).line, availability(of: line).isAvailable else { message = "Slot not valid"; return }
        message = nil
        scanResult = nil
        rejectsResult = nil; receptionResult = nil
        queue = [.slotAdopt(slot), .status, .config]
        sendNext()
    }

    /// Trims the RTC frequency from the drift figure, then reads `STATUS` again. Runs only on the user's button.
    /// The firmware answers `ERR NO_DRIFT` without a figure of 24 h or more and `ERR READ_ONLY` on BLE with `ble_console` 1.
    func trimRtc() {
        guard isIdle, canSet, diagnostics?.rtcTrim?.canTrim == true else { return }
        message = nil
        queue = [.rtcTrim, .status]
        sendNext()
    }

    /// Syncs the clock over Wi-Fi (`NTP SYNC`), then reads `STATUS` again. Runs only on the user's button and on USB.
    /// The firmware answers `ERR NO_WIFI`, `ERR NTP_FAILED <reason>` and `ERR NOT_OVER_BLE`; the texts come from `ntpSyncMessage`.
    func syncClockOverWifi() {
        guard isIdle, canSet else { return }
        guard SlotAssignment.ntpSyncAllowed(onUsb: transport == .usb) else { message = ConsoleCommand.ntpSyncMessage("ERR NOT_OVER_BLE"); return }
        message = nil
        queue = [.ntpSync, .status]
        sendNext()
    }

    /// Chime alert name.
    static func chimeName(_ bit: Int) -> String {
        switch bit {
        case 0: return "Freezer / frost"
        case 1: return "Humidity / mold"
        case 2: return "Noise level"
        case 3: return "Sensor lost"
        case 4: return "Charge complete"
        case 5: return "Ventilation"
        case 6: return "Sensor battery"
        case 7: return "Heat index"
        default: return "Alert \(bit)"
        }
    }

    /// Changes of the form against the last `CONFIG` reply, in schema order.
    var changes: [ConfigChange] {
        guard let config else { return [] }
        let merged = config.values.merging(draft) { _, new in new }
        return ConfigSchema.diff(old: config.values, new: merged)
    }

    /// Conflict warnings for the form values. They never block the batch.
    var configWarnings: [ConfigWarning] {
        guard let config else { return [] }
        return ConfigSchema.warnings(config: config, draft: draft)
    }

    /// Problem text by key for the changed values.
    var problems: [String: String] { ConfigSchema.problems(changes: changes, allValues: config?.values ?? [:]) }

    /// Warning when the batch lowers `ble_console` on the BLE link: later commands may get no reply.
    var bleConsoleWarning: String? {
        guard transport == .bluetooth,
              let c = changes.first(where: { $0.key == "ble_console" }), (Int(c.new) ?? 0) < 2 else { return nil }
        return "ble_console below 2 over BLE stops SET. Apply it alone, or use the USB serial link."
    }

    /// Apply is allowed with changes, no problem, an idle link and a console that takes `SET`.
    var canApply: Bool {
        canSet && !changes.isEmpty && problems.isEmpty && alertLimitEdits.isEmpty
            && pendingCommand == nil && queue.isEmpty && batch == nil
    }

    /// Sends one `SET` for each changed key, stops at the first `ERR` reply and reads `CONFIG` at the end.
    func applyChanges() {
        guard canApply else { message = "Apply not allowed"; return }
        message = nil
        batchSummary = nil
        if changes.contains(where: { SlotAssignment.isMacKey($0.key) }) { scanResult = nil; rejectsResult = nil; receptionResult = nil } // slot column goes stale
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    // MARK: Setup assistant. Each method runs on one user click and sends the commands of that click.

    func openSetup() { setup = SetupAssistant(); setupChosen = nil; setupName = ""; setupReference = 0 }
    /// A running batch must finish first: a close in the middle would leave a half assignment.
    func closeSetup() {
        if let a = setup, a.pending != nil, !a.isStopped { message = "Wait for the running command"; return }
        setup = nil
    }

    func setupScan() { setupChosen = nil; runSetup { $0.beginScan(onUsb: transport == .usb) } }
    func setupChoose(mac: String, name: String) { setup?.choose(mac: mac, name: name) }
    func setupAssign() {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        scanResult = nil // the slot column is stale once the SET runs
        rejectsResult = nil; receptionResult = nil // the rows describe the state before the change
        runSetup { [status, config] in $0.beginAssign(status: status, config: config) }
    }
    func setupCheckReception() { runSetup { $0.checkReception() } }
    func setupCalibrate(reference: Int) { runSetup { $0.beginCalibrate(reference: reference) } }
    func setupApply() {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        runSetup { [config] in $0.beginApply(config: config) }
    }

    func setupApplyOutdoor() {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        runSetup { [week, config] in $0.beginApplyOutdoor(week: week, config: config) }
    }

    func setupApplyDoor() {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        runSetup { [week, config] in $0.beginApplyDoor(week: week, config: config) }
    }

    private func runSetup(_ action: (inout SetupAssistant) -> ConsoleCommand?) {
        guard var assistant = setup else { return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        let command = action(&assistant)
        setup = assistant
        guard let command else { return }
        queue = [command]
        sendNext()
        // A failed send ended the assistant through the link-lost path. A command without a console line never left.
        if pendingCommand == nil, var a = setup, a.pending != nil, !a.isStopped {
            a.commandNotSent()
            setup = a
        }
    }

    /// Hands the reply of an assistant command to the assistant, then sends the next command of its batch.
    private func advanceSetup(_ cmd: ConsoleCommand, _ reply: ConsoleReply) {
        guard var assistant = setup, assistant.pending == cmd else { return }
        assistant.receive(reply)
        if cmd == .config, !assistant.isStopped, assistant.step == .verify || assistant.step == .done {
            // The batch ended: the stored hours hold the old offsets, so a new CALIB must follow.
            clearCalibration()
            if let mac = assistant.chosenMac, !assistant.isStopped { scanNames[mac] = nil }
        }
        let next = assistant.nextCommand()
        if next?.data == nil, next != nil { assistant.commandNotSent() }
        setup = assistant
        guard let next, next.data != nil else { return }
        queue = [next]
    }

    private func sendNextBatchCommand() {
        guard let cmd = batch?.next() else { return }
        queue = [cmd]
        sendNext()
    }

    /// Reads the keys that differ from the default (`CONFIG CHANGED`, USB and BLE at each `ble_console` level).
    func readConfigChanged() {
        guard isIdle else { message = "Wait for the running command"; return }
        message = nil
        queue = [.configChanged]
        sendNext()
    }

    /// Reset of one changed key: allowed with a console that takes `SET`, not for `ble_console` 1, and only when
    /// the default is a value that the console can send.
    func canReset(_ entry: ConfigChangedEntry) -> Bool {
        canSet && consoleLevel != 1 && isIdle && draft.isEmpty && alertLimitEdits.isEmpty && // the CONFIG reply of the batch drops unsaved edits
             !ConfigSchema.resetChanges(for: entry).isEmpty
    }

    /// Sends `SET <key>=<default>` through `ConfigBatch`, then `CONFIG`, then `CONFIG CHANGED`.
    func resetToDefault(_ entry: ConfigChangedEntry) {
        let changes = ConfigSchema.resetChanges(for: entry)
        guard canReset(entry), !changes.isEmpty else { message = "Reset not allowed"; return }
        message = nil
        batchSummary = nil
        if SlotAssignment.isMacKey(entry.key) { scanResult = nil; rejectsResult = nil; receptionResult = nil }
        // `ble_console` can end the console: the user reads the list again.
        rereadChangedAfterBatch = entry.key != "ble_console"
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    // MARK: Alert limits view. The user's Apply click sends the SET commands, then CONFIG.

    /// Input text of the keys that the user touched in the alert limits view.
    var alertLimitEdits: [String: String] = [:]

    /// True while the batch of `applyAlertLimits` runs; only then the CONFIG reply drops the alert edits.
    private var alertLimitsBatchRunning = false

    /// Needs a read `CONFIG`: without it the form cannot tell the panel value from the default.
    var alertLimitsCanEdit: Bool { consoleConnected && config != nil && AlertLimits.canEdit(transportIsUsb: transport == .usb, consoleLevel: consoleLevel) }

    var alertLimitsPlan: AlertLimits.Plan { AlertLimits.plan(edits: alertLimitEdits, config: config) }

    /// Sends one `SET` for each changed limit, stops at the first `ERR` reply and reads `CONFIG` at the end.
    func applyAlertLimits() {
        guard alertLimitsCanEdit, isIdle, draft.isEmpty else { message = "Apply not allowed"; return }
        guard case .commands(let commands) = alertLimitsPlan, !commands.isEmpty else { return }
        message = nil
        batchSummary = nil
        alertLimitsBatchRunning = true // the CONFIG reply at the end shows the panel state and drops the edits
        batch = ConfigBatch(commands: commands)
        sendNextBatchCommand()
    }

    /// Starts one 4 s BLE scan of the panel. USB serial only: the firmware replies `ERR NOT_OVER_BLE` on BLE.
    func scan() {
        guard SlotAssignment.scanAllowed(onUsb: transport == .usb) else { message = "SCAN needs the USB serial link"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        queue = [.scan]
        sendNext()
    }

    /// Reads the rejected packets of the last BLE scan with `REJECTS`. Runs only on the user's button, on USB and on BLE.
    func readRejects() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        queue = [.rejects]
        sendNext()
    }

    /// Reads the tiles behind each active alert with `ALERTS`. Runs only on a tap of the alert line, on USB and on BLE.
    func readAlerts() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        alertsResult = nil; alertsError = nil // the old causes must not stay beside a new read
        queue = [.alerts]
        sendNext()
    }

    /// Reads the scan mask of each slot with `RECEPTION`. Runs only on the user's button, on USB and on BLE.
    func readReception() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        message = nil
        receptionResult = nil
        queue = [.reception]
        sendNext()
    }

    /// Reads the calibration age of each sensor with `CALIB AGE`. Runs only on the user's button, on USB and on BLE.
    func readCalibAge() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        message = nil
        calibAgeResult = nil
        queue = [.calibAge]
        sendNext()
    }

    /// Reads the newest climate rows with `TAIL <rows>`. Runs only on the user's button, on USB and on BLE.
    func readTail(rows: Int) {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        guard ConsoleCommand.tail(rows).line != nil else { message = "Row count must be 1 to 72"; return }
        message = nil
        tailResult = nil
        queue = [.tail(rows)]
        sendNext()
    }

    /// Reads the newest daily rows with `DAYS <rows>`. Runs only on the user's button, on USB and on BLE.
    func readDays(rows: Int) {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        guard ConsoleCommand.days(rows).line != nil else { message = "Day count must be 1 to 31"; return }
        message = nil
        daysResult = nil
        queue = [.days(rows)]
        sendNext()
    }

    /// Runs the onboard hardware checks with `SELFTEST`. Runs only on the user's button, on USB and on BLE.
    func runSelfTest() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        message = nil
        selfTestResult = nil
        selfTestLines = []
        queue = [.selfTest]
        sendNext()
    }

    /// Starts or stops the repeated scan: `SCAN` every 15 s for at most 10 minutes. USB serial only.
    func setRepeatScan(_ on: Bool) {
        guard on else { stopRepeatScan(.user); return }
        // A SCAN in flight from an older series must not reply into the new one.
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard consoleConnected, scanSeries.start(onUsb: transport == .usb) else {
            message = "SCAN needs the USB serial link"
            return
        }
        repeatTask?.cancel()
        repeatTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, self.scanSeries.shouldScan() else { return }
                if self.pendingCommand == nil, self.queue.isEmpty, self.batch == nil { self.scan() }
                try? await Task.sleep(for: .seconds(ScanSeries.intervalSeconds))
            }
        }
    }

    /// Starts or stops the salt test watch: `HISTORY N 6` every 10 minutes (`HISTORY N` for an older firmware) for at most 8 hours.
    func setSaltWatch(_ on: Bool, sensor: Int) {
        guard on else { stopSaltWatch(.user); return }
        guard consoleConnected else { message = "Connect the console first"; return }
        guard ConsoleCommand.historySensor(sensor).line != nil else { message = "Sensor must be 0 to 10"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        saltWatchSensor = sensor
        saltProgress.start()
        saltWatchTask?.cancel()
        saltWatchTask = Task { [weak self] in
            // `self` is not held across the sleep, so a closed window can free the model.
            while !Task.isCancelled {
                guard let go = self?.pollSaltWatch(sensor: sensor), go else { return }
                try? await Task.sleep(for: .seconds(SaltProgress.intervalSeconds))
            }
        }
    }

    /// One tick of the salt watch. A tick while another command runs is skipped without a catch-up; the next tick reads the same 6 hours.
    /// Returns false when the watch is over. The toggle is the user action;
    /// the watch also runs on BLE, where the firmware allows `HISTORY` at each `ble_console` level.
    private func pollSaltWatch(sensor: Int) -> Bool {
        guard saltProgress.shouldPoll() else { return false }
        if pendingCommand == nil, queue.isEmpty, batch == nil {
            queue = [saltProgress.historyCommand(sensor: sensor)]
            sendNext()
        }
        return true
    }

    private static func isSaltHistory(_ cmd: ConsoleCommand) -> Bool {
        switch cmd {
        case .historySensor, .historySensorHours: return true
        default: return false
        }
    }

    func stopSaltWatch(_ reason: SaltProgress.StopReason) {
        saltProgress.stop(reason)
        saltWatchTask?.cancel()
        saltWatchTask = nil
    }

    func stopRepeatScan(_ reason: ScanSeries.StopReason) {
        scanSeries.stop(reason)
        repeatTask?.cancel()
        repeatTask = nil
    }

    /// Reads the frame of the panel with `SCREEN`. USB serial only: the firmware replies `ERR NOT_OVER_BLE` on BLE.
    func refreshPanelImage() {
        guard SlotAssignment.screenAllowed(onUsb: transport == .usb) else { message = "SCREEN needs the USB serial link"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        queue = [.screen]
        sendNext()
    }

    /// Saves the values of the last `CONFIG` reply as a `config.ini` text file. Runs only on a user action.
    func saveBackup() {
        guard let config else { message = "Read CONFIG first"; return }
        let panel = NSSavePanel()
        panel.nameFieldStringValue = "config.ini"
        panel.canCreateDirectories = true
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            try Data(ConfigBackup.render(values: config.values).utf8).write(to: url, options: .atomic)
            message = "Backup saved: \(url.lastPathComponent)"
        } catch {
            message = "Backup failed: \(error.localizedDescription)"
        }
    }

    /// The Markdown calibration report of the replies read so far; a part that was not read shows `--`.
    func calibrationReportText(now: Date = Date()) -> String {
        let log = calibrationReadLog
        return CalibrationReport.render(
            generated: now,
            version: .init(version, date: log.date(.version)),
            changed: .init(configChanged, date: log.date(.configChanged)),
            spread: .init(spread, date: log.date(.spread)),
            age: .init(calibAgeResult, date: log.date(.calibAge)),
            salt: .init(salt, date: log.date(.salt)),
            saltMagnesium: .init(saltMagnesium, date: log.date(.saltMagnesium)))
    }

    /// Saves the calibration report as a Markdown file. Runs only on a user action; sends no command.
    func saveCalibrationReport() {
        let panel = NSSavePanel()
        panel.nameFieldStringValue = "calibration-report.md"
        panel.canCreateDirectories = true
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            try Data(calibrationReportText().utf8).write(to: url, options: .atomic)
            message = "Report saved: \(url.lastPathComponent)"
        } catch {
            message = "Report failed: \(error.localizedDescription)"
        }
    }

    /// Reads a backup file and opens the restore review. The file is not sent before the user confirms.
    func loadBackup() {
        guard config != nil else { message = "Read CONFIG first"; return }
        let panel = NSOpenPanel()
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        guard panel.runModal() == .OK, let url = panel.url else { return }
        do {
            let values = try url.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey])
            guard values.isRegularFile == true else { message = "Backup refused: not a regular file"; return }
            let size = values.fileSize ?? 0
            guard size <= ConfigBackup.maxBytes else { throw ConfigBackupError.tooLarge } // no read of a large file
            restore = try ConfigBackup.parse(Data(contentsOf: url))
            restoreFileName = url.lastPathComponent
            showRestore = true
            message = nil
        } catch let error as ConfigBackupError {
            message = "Backup refused: \(error.text)"
        } catch {
            message = "Backup not readable: \(error.localizedDescription)"
        }
    }

    /// Changes of the loaded backup against the last `CONFIG` reply, in schema order.
    var restoreChanges: [ConfigChange] {
        guard let config, let restore else { return [] }
        return restore.changes(current: config.values)
    }

    var restoreProblems: [String: String] {
        ConfigSchema.problems(changes: restoreChanges, allValues: config?.values ?? [:])
    }

    var restoreWarning: String? {
        guard transport == .bluetooth,
              let c = restoreChanges.first(where: { $0.key == "ble_console" }), (Int(c.new) ?? 0) < 2 else { return nil }
        return "ble_console below 2 over BLE stops SET. Apply it alone, or use the USB serial link."
    }

    /// Restore is allowed with changes, no problem, no rejected line, an idle link and a console that takes `SET`.
    var canRestore: Bool {
        canSet && !restoreChanges.isEmpty && restoreProblems.isEmpty && restore?.rejected.isEmpty == true
            && pendingCommand == nil && queue.isEmpty && batch == nil
    }

    func closeRestore() {
        showRestore = false
        restore = nil
        restoreFileName = nil
    }

    /// Sends only the changed keys of the backup through `ConfigBatch` (`SET` commands, then `CONFIG`).
    func applyRestore() {
        guard canRestore else { message = "Restore not allowed"; return }
        let changes = restoreChanges
        closeRestore()
        message = nil
        batchSummary = nil
        if changes.contains(where: { SlotAssignment.isMacKey($0.key) }) { scanResult = nil; rejectsResult = nil; receptionResult = nil }
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    // MARK: Config profiles (named key sets, for example Winter and Summer)

    /// Stored profiles of the editor (`UserDefaults`); `profileList` is read again after each save and delete.
    private let profileStore = ConfigProfileStore(store: UserDefaults.standard)

    /// Saves the changed keys of the form as profile `name`. Excluded keys (names, MACs, offsets, gains) drop out.
    func saveProfile(name: String) {
        do {
            let profile = try ConfigProfile.make(name: name, changes: changes)
            guard profileStore.save(profile) else { message = "Profile limit \(ConfigProfileStore.maxProfiles) reached. Delete one first"; return }
            profileList = profileStore.profiles()
            message = "Profile saved: \(profile.name) (\(profile.values.count) keys)"
        } catch let failure as ConfigProfile.Failure {
            message = failure.text
        } catch {
            message = error.localizedDescription
        }
    }

    func deleteProfile(_ name: String) {
        profileStore.remove(name: name)
        profileList = profileStore.profiles()
        if profileReview?.name == name { profileReview = nil }
    }

    /// Opens the review sheet; nothing is sent before the user confirms.
    func reviewProfile(_ profile: ConfigProfile) { profileReview = profile }

    /// Plan of the reviewed profile against the last `CONFIG` reply.
    var profilePlan: ConfigProfile.Plan? {
        guard let config, let profileReview else { return nil }
        return profileReview.plan(current: config.values)
    }

    var profileWarning: String? {
        guard transport == .bluetooth, let c = profilePlan?.changes.first(where: { $0.key == "ble_console" }), (Int(c.new) ?? 0) < 2 else { return nil }
        return "ble_console below 2 over BLE stops SET. Apply it alone, or use the USB serial link."
    }

    var canApplyProfile: Bool {
        canSet && profilePlan?.canApply == true && draft.isEmpty && alertLimitEdits.isEmpty // the CONFIG reply of the batch drops unsaved edits
            && pendingCommand == nil && queue.isEmpty && batch == nil
    }

    func closeProfileReview() { profileReview = nil }

    /// Sends only the keys that differ from the panel through `ConfigBatch` (`SET` commands, then `CONFIG`).
    func applyProfile() {
        guard canApplyProfile, let plan = profilePlan else { message = "Profile apply not allowed"; return }
        profileReview = nil
        message = nil
        batchSummary = nil
        batch = ConfigBatch(changes: plan.changes)
        sendNextBatchCommand()
    }

    /// Calibration changes of the selected proposals against the last `CONFIG` reply.
    var calibrationChanges: [ConfigChange] {
        calibration?.changes(selecting: calibrationSelection, current: config?.values) ?? []
    }

    private func clearCalibration() {
        calibration = nil
        calibrationSelection = []
        salt = nil
        saltMagnesium = nil
        twoPointMessage = nil
    }

    /// Gain and offset from the two salt results, or the reason why there is none.
    var twoPoint: Result<TwoPointCalibration.Result, TwoPointCalibration.Failure>? {
        guard salt != nil, saltMagnesium != nil else { return nil }
        do {
            return .success(try TwoPointCalibration.compute(naCl: salt, mgCl2: saltMagnesium, current: config?.values))
        } catch let failure as TwoPointCalibration.Failure {
            return .failure(failure)
        } catch {
            return .failure(.notMeasured)
        }
    }

    /// The voltage field as mV, or `nil` for text that is not a whole number in the firmware range.
    var batteryMeasuredMillivolts: Int? { BatteryCalReply.parseMillivolts(batteryMeasuredText) }

    /// Config changes of the last `BATTERY CAL` proposal against the last `CONFIG` reply.
    var batteryCalChanges: [ConfigChange] {
        batteryCal?.changes(current: config?.values) ?? []
    }

    /// Sends `BATTERY CAL <mV>` with the voltage of the multimeter. Runs only on the user's button press; no config change.
    func batteryCalibrate() {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard let mv = batteryMeasuredMillivolts else { message = "Enter the measured voltage in mV (2500 to 4400)"; return }
        message = nil
        batchSummary = nil
        batteryCal = nil
        queue = [.batteryCal(mv)]
        sendNext()
    }

    /// Sends `SET battery_offset_mv=<N>` through `ConfigBatch` (then `CONFIG`). Runs only on the user's button press.
    func applyBatteryCal() {
        let changes = batteryCalChanges
        guard !changes.isEmpty else { message = "No change to apply"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        pendingCheckApply = nil
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    /// Reads `SALT N MGCL2`. Runs only on the user's button press; the firmware reads the RTC copy.
    func saltMagnesiumCheck(sensor: Int) {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard ConsoleCommand.saltMagnesium(sensor).line != nil else { message = "Sensor must be 0 to 10"; return }
        message = nil
        batchSummary = nil
        saltMagnesium = nil
        twoPointMessage = nil
        queue = [.saltMagnesium(sensor)]
        sendNext()
    }

    /// Sends the two-point result through `ConfigBatch`. A gain outside the key range gives an error text and no `SET`.
    func applyTwoPoint() {
        guard case let .success(result)? = twoPoint else {
            if case let .failure(failure)? = twoPoint { twoPointMessage = failure.text }
            return
        }
        twoPointMessage = nil
        let changes = result.changes(current: config?.values ?? [:])
        guard !changes.isEmpty else { message = "Gain and offset are already active"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        if case let .measured(m, _)? = salt?.outcome, let n = CalibrationCheckRecord.sensorNumber(m.name) {
            pendingCheckApply = (.salt, n, changes)
        } else {
            pendingCheckApply = nil
        }
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    /// Calibration changes of the salt proposal against the last `CONFIG` reply.
    var saltChanges: [ConfigChange] {
        salt?.changes(selected: saltSelected, current: config?.values) ?? []
    }

    /// Reads the salt check of `SALT N`. Runs only on the user's button press; the firmware reads the RTC copy.
    func saltCheck(sensor: Int) {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard ConsoleCommand.salt(sensor).line != nil else { message = "Sensor must be 0 to 10"; return }
        message = nil
        batchSummary = nil
        salt = nil
        saltSelected = true
        twoPointMessage = nil
        queue = [.salt(sensor)]
        sendNext()
    }

    /// Sends the salt proposal through `ConfigBatch` (`SET` command, then `CONFIG`).
    func applySalt() {
        let changes = saltChanges
        guard !changes.isEmpty else { message = "No proposal selected"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        if case let .measured(m, _)? = salt?.outcome, let n = CalibrationCheckRecord.sensorNumber(m.name) {
            pendingCheckApply = (.salt, n, changes)
        } else {
            pendingCheckApply = nil
        }
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    /// Wall factor changes of the last `FRSI` proposal against the last `CONFIG` reply.
    var frsiChanges: [ConfigChange] {
        frsi?.changes(current: config?.values) ?? []
    }

    /// Config changes of the selected `SPREAD` proposals against the last `CONFIG` reply.
    var spreadChanges: [ConfigChange] {
        spread?.changes(selecting: spreadSelection, current: config?.values) ?? []
    }

    /// Sends the selected `SPREAD` proposals through `ConfigBatch` (`SET` commands, then `CONFIG`), then `SPREAD` again.
    func applySpread() {
        let changes = spreadChanges
        guard !changes.isEmpty else { message = "No proposal selected"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        respreadAfterBatch = true
        // A quick read has no hour window, so its apply makes no later check record.
        if spreadReplyHours == ConsoleCommand.spreadQuickTag {
            pendingCheckApply = nil
        } else {
            pendingCheckApply = (.spread, spreadReplyHours, changes)
        }
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    private static func isToday(_ cmd: ConsoleCommand) -> Bool {
        if case .todaySensor = cmd { return true }
        return cmd == .today
    }

    /// Reads the range since local midnight with `TODAY`. Runs only on the user's button, on USB and on BLE.
    func readToday() {
        guard consoleConnected else { message = "Console not connected"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil, !reportRunning else { message = "Wait for the running command"; return }
        message = nil
        today = nil
        todayKeepOnly = nil
        if let room = todayRoom, ConsoleCommand.todaySensor(room).line != nil {
            queue = [.todaySensor(room)]
        } else {
            queue = [.today]
        }
        sendNext()
    }

    /// Set by the drift button of the sensor health rows; `CalibrationView` scrolls to itself and clears it.
    var calibrationFocusRequest = false

    /// Drift shortcut: asks the view to show `CalibrationView` and reads `SPREAD`. Runs only on the user's button press.
    func openCalibrationForDrift() {
        guard spreadCheck() else { return }
        calibrationFocusRequest = true
    }

    /// `Calibrate` action of the calibration age warning: selects the sensor as reference and shows `CalibrationView`.
    func openCalibration(sensor: Int) {
        calibrationReference = sensor
        calibrationFocusRequest = true
    }

    /// Reads `STATUS` once when the user picks Quick, so the `Needs USB power` gate sees the current power source.
    func refreshPowerForQuick() {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else {
            message = "Wait for the running command, then pick Quick again"
            return
        }
        queue = [.status]
        sendNext()
    }

    /// Reads the co-location check of `SPREAD`. Runs only on the user's button press; the firmware reads the RTC copy.
    /// Returns false when the command did not start.
    @discardableResult
    func spreadCheck() -> Bool {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return false }
        let command = ConsoleCommand.spreadCommand(tag: spreadHours)
        guard command.line != nil else { message = "Pick 6 to 24 hours"; return false }
        if command == .spreadQuick, let text = ConsoleCommand.spreadQuickBlockText(powerSource: status?.powerSource) {
            message = text
            spread = nil // the proposals of another window must not stay appliable
            return false
        }
        message = nil
        batchSummary = nil
        spread = nil
        spreadSelection = []
        spreadReplyHours = spreadHours
        queue = [command]
        sendNext()
        return true
    }

    /// Reads the wall factor of `FRSI R W`. Runs only on the user's button press; the firmware reads the RTC copy.
    func frsiCheck(room: Int, wall: Int) {
        let hours = frsiHours
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard room != wall, ConsoleCommand.frsi(room: room, wall: wall, hours: hours).line != nil else {
            message = "Pick two different sensors, the wall must be a slot and the window 3 to 24 hours"; return
        }
        message = nil
        batchSummary = nil
        frsi = nil
        frsiReplyHours = hours
        queue = [.frsi(room: room, wall: wall, hours: hours)]
        sendNext()
    }

    /// Sends `SET wall_frsi_pct=<N>` through `ConfigBatch` (`SET` command, then `CONFIG`).
    func applyFrsi() {
        let changes = frsiChanges
        guard !changes.isEmpty else { message = "No proposal to apply"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    /// Reads the histories comparison of `CALIB N`. Runs only on the user's button press; the firmware reads the RTC copy.
    func calibrate(reference: Int) {
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard ConsoleCommand.calib(reference).line != nil else { message = "Reference must be 0 to 10"; return }
        message = nil
        batchSummary = nil // an old batch result must not look like the result of this run
        calibration = nil
        calibrationSelection = []
        queue = [.calib(reference)]
        sendNext()
    }

    /// Sends the selected proposals through `ConfigBatch` (`SET` commands, then `CONFIG`).
    func applyCalibration() {
        let changes = calibrationChanges
        guard !changes.isEmpty else { message = "No proposal selected"; return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        // No canSet gate: the firmware answers ERR READ_ONLY on BLE with ble_console 1, and the batch summary shows it.
        message = nil
        batchSummary = nil
        pendingCheckApply = (.calib, calibration.flatMap { CalibrationCheckRecord.sensorNumber($0.reference) } ?? calibrationReference, changes)
        batch = ConfigBatch(changes: changes)
        sendNextBatchCommand()
    }

    /// Jump guard advice from the loaded event ring and the last `CONFIG` reply.
    /// Hidden after a batch that changed `jump_limit_c` until the next `EVENTS` read: the old ring lacks the new `CONFIG_SET` row, so
    /// the old drops would give a second advice for the raised limit.
    var jumpAdvice: [JumpAdvice] {
        jumpAdviceApplied ? [] : JumpAdvice.evaluate(events: events, config: config, now: Date())
    }

    private var jumpAdviceApplied = false

    /// Sends the proposal of one advice through `ConfigBatch` (`SET`, then `CONFIG`). Runs on a user action only.
    func applyJumpAdvice(_ advice: JumpAdvice) {
        guard isIdle else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        batch = ConfigBatch(changes: [advice.change])
        sendNextBatchCommand()
    }

    /// `LIST` and `DUMP` run only on the USB serial link; the firmware replies `ERR NOT_OVER_BLE` on BLE.
    var canArchive: Bool { consoleConnected && transport == .usb }

    /// Reads the file list of the MicroSD card.
    func listArchive() {
        guard canArchive else { message = "LIST needs the USB serial link"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        archiveSummary = nil
        archiveFiles = []
        archiveSelection = []
        archiveChecks = [:]
        queue = [.list]
        sendNext()
    }

    /// Sends one `VERIFY` for each listed file, one after the other. The card mounts for each command; USB only.
    func verifyArchive() {
        guard canArchive else { message = "VERIFY needs the USB serial link"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        let commands = LogArchive.verifyCommands(for: archiveFiles)
        guard !commands.isEmpty else { message = "List the card files first"; return }
        message = nil
        archiveChecks = [:]
        isCheckingArchive = true
        archiveSummary = "Checking \(commands.count) file(s)"
        queue = commands
        sendNext()
    }

    /// Files with a `VERIFY` result; a file with an error reply does not count.
    private var checkedArchiveFiles: Int {
        archiveChecks.values.filter { if case .done = $0 { return true }; return false }.count
    }

    private func finishVerify(_ cmd: ConsoleCommand, result: ArchiveCheck) {
        guard case let .verify(name) = cmd else { return }
        archiveChecks[name] = result
        guard queue.isEmpty else { return }
        isCheckingArchive = false
        let checked = checkedArchiveFiles
        let bad = archiveChecks.values.filter(\.isBad).count
        // A run that an error stopped leaves later files without an entry: they count as not checked too.
        archiveSummary = "Checked \(checked) file(s): \(bad) with bad rows, \(archiveFiles.count - checked) not checked"
    }

    /// Selects the files that a folder lacks or holds with another size, and the file of the current month.
    func selectNewArchiveFiles(now: Date = Date()) {
        guard let folder = archiveFolder else { return }
        let c = Calendar.current.dateComponents([.year, .month], from: now)
        let plan = LogArchive.plan(remote: archiveFiles, localSizes: LogArchive.localSizes(in: folder),
                                   year: c.year ?? 0, month: c.month ?? 0)
        archiveSelection = Set(plan.map(\.name))
    }

    /// Downloads the selected files one after the other into the folder. Each file is stored only after a correct CRC-32.
    func downloadSelected() {
        guard canArchive else { message = "DUMP needs the USB serial link"; return }
        guard let folder = archiveFolder else { message = "Choose a folder first"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        let selected = archiveFiles.filter { archiveSelection.contains($0.name) }
        let names = selected.filter(LogArchive.isDownloadable).map(\.name)
        guard !names.isEmpty else { message = selected.isEmpty ? "No file selected" : "Selected files are too large"; return }
        message = selected.count > names.count ? "Skipped \(selected.count - names.count) file(s) above 16 MiB" : nil
        downloadStats = (0, 0)
        downloadFolder = folder
        archiveSummary = "Downloading \(names.count) file(s)"
        queue = names.map { .dump($0) }
        sendNext()
    }

    private func finishDownload(_ cmd: ConsoleCommand, text: String?) {
        guard case let .dump(name) = cmd else { return }
        if let text { downloadStats.failed += 1; message = "\(name): \(text)" }
        if queue.isEmpty {
            if dailyFolder != nil, let folder = downloadFolder { dailyFolder = DailyLog.load(from: folder) } // visible charts follow the new files
            if alertStats != nil, let folder = downloadFolder { alertStats = AlertStats.load(from: folder) } // the alert statistics follow the new files
            if climateData != nil { showClimateCharts() } // the hourly charts follow the new files too
            downloadFolder = nil
            archiveSummary = "Saved \(downloadStats.saved), failed \(downloadStats.failed)"
        }
    }

    /// Sets (`mac`) or clears (`nil`) the fixed MAC of one slot, then reads `CONFIG` and scans again.
    func assign(slot: Int, mac: String?) {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard let cmd = SlotAssignment.command(slot: slot, mac: mac), cmd.line != nil else {
            message = "Slot or MAC not valid"
            return
        }
        if mac != nil, let warning = SlotAssignment.disabledWarning(slot: slot, config: config) {
            message = warning
            return
        }
        if let mac, let warning = SlotAssignment.warning(slot: slot, mac: mac, config: config) {
            message = warning // the firmware rejects a MAC that another slot holds as fixed MAC
            return
        }
        message = nil
        scanResult = nil // the slot column is stale once the SET runs; the scan below reloads it
        rejectsResult = nil; receptionResult = nil // the rows describe the state before the change
        queue = [cmd, .config]
        if transport == .usb { queue.append(.scan) } // the slot column of the old scan is stale now
        sendNext()
    }

    /// Turns one slot off or on (`SET slotN_enabled=<0|1>`), then reads `CONFIG`. Sends nothing without a cached
    /// `CONFIG` reply or when the slot already holds the value.
    func setSlotEnabled(slot: Int, enabled: Bool) {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard let cmd = SlotAssignment.enableCommand(slot: slot, enabled: enabled, config: config), cmd.line != nil else {
            message = config == nil ? "Read CONFIG first" : "Slot \(slot) already has this value"
            return
        }
        message = nil
        rejectsResult = nil; receptionResult = nil // a disabled slot changes the reject reasons
        queue = [cmd, .config]
        sendNext()
    }

    /// Binds a name to a sensor: `SET slotN_mac`, then `SET slotN_name` for a name that is not empty, through
    /// `ConfigBatch` (the first `ERR` stops it, then `CONFIG`).
    func assign(slot: Int, mac: String, name: String) {
        guard canSet else { message = "SET needs ble_console=2 or the USB serial link"; return }
        guard pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        guard let commands = SlotAssignment.batch(slot: slot, mac: mac, name: name) else {
            message = "Slot, MAC or name not valid (up to \(SlotAssignment.maxNameChars) characters: A-Z, 0-9, -)"
            return
        }
        if let warning = SlotAssignment.disabledWarning(slot: slot, config: config) {
            message = warning
            return
        }
        if let warning = SlotAssignment.warning(slot: slot, mac: mac, config: config) {
            message = warning
            return
        }
        message = nil
        batchSummary = nil
        scanResult = nil // the slot column is stale once the SET runs
        rejectsResult = nil; receptionResult = nil // the rows describe the state before the change
        assigningMac = mac
        batch = ConfigBatch(commands: commands)
        sendNextBatchCommand()
    }

    private func sendNext() {
        guard pendingCommand == nil, !queue.isEmpty else { return }
        let cmd = queue.removeFirst()
        guard let data = cmd.data else { return }
        pendingCommand = cmd
        assembler.reset()
        activeLink.send(data)
        guard pendingCommand != nil else { return } // a failed send already abandoned the command
        armTimeout(for: cmd)
    }

    /// Fails the running command after 10 s without a received chunk. Each chunk restarts the timer.
    private func armTimeout(for cmd: ConsoleCommand) {
        guard transport == .usb else { return } // the BLE watchdog of the scanner owns the BLE timeouts
        timeout?.cancel()
        timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(SlotAssignment.timeoutSeconds(for: cmd)))
            guard !Task.isCancelled else { return }
            guard let self else { return }
            message = "No reply to \(cmd.line ?? "command")"
            if runningCheck?.command == cmd { endCheck(unavailable: "No reply") }
            failReport(reason: "no reply", pending: cmd)
            if case .dump = cmd { archiveSummary = "Download stopped, saved \(downloadStats.saved), failed \(downloadStats.failed)" }
            if case let .verify(name) = cmd { archiveChecks[name] = .failed("no reply"); isCheckingArchive = false; archiveSummary = "Check stopped (no reply), \(checkedArchiveFiles) of \(archiveFiles.count) file(s) checked" }
            if cmd == .scan { scanResult = nil; stopRepeatScan(.scanFailed) } // no reply ends the repeat
            if Self.isSaltHistory(cmd) { stopSaltWatch(.replyFailed) }
            if cmd == .screen { panelImage = nil }
            if cmd == .rejects { rejectsResult = nil }
            if cmd == .alerts { alertsResult = nil; alertsError = message }
            if cmd == .reception { receptionResult = nil }
            if cmd == .calibAge { calibAgeResult = nil }
            if cmd == .crash { crashResult = nil; crashError = "No reply" }
            if cmd == .configChanged { configChanged = nil }
            if case .tail = cmd { tailResult = nil }
            if case .days = cmd { daysResult = nil }
            if Self.isToday(cmd) { today = nil }
            if cmd == .today { todayKeepOnly = nil } // a timed-out fallback must not filter the next read
            if case .eventsNewest = cmd { recentEvents = .empty }
            if cmd == .selfTest { selfTestResult = nil; selfTestLines = [] }
            pendingCommand = nil
            queue.removeAll()
            endBatchAfterLoss()
            assembler.reset() // a late reply must not reach the next command
        }
    }

    /// Next step of the batch: the next `SET`, or at the end the `CONFIG` refresh and the summary.
    private func advanceBatch() {
        guard var b = batch else { return }
        if b.isFinished {
            batchSummary = b.summary
            batch = nil
            storeCalibrationCheck(applied: b)
            if b.applied.contains(BatteryCalReply.key) { batteryCal = nil } // the proposal is applied, so the card is old
            if b.applied.contains(JumpAdvice.key) { jumpAdviceApplied = true } // any batch that changed the limit
            if rereadChangedAfterBatch, !b.configFailed {
                rereadChangedAfterBatch = false
                queue = [.configChanged] // the form shows the keys that still differ
                sendNext()
            } else {
                rereadChangedAfterBatch = false
                configChanged = nil // another batch or a failed CONFIG: the old list does not match the panel
            }
            clearCalibration() // the stored hours hold the old offsets, so a new CALIB must follow
            if respreadAfterBatch {
                respreadAfterBatch = false
                let summary = batchSummary
                // A blocked quick read (battery power) leaves no reply: the old proposals no longer match the panel.
                if !spreadCheck() { spread = nil }
                batchSummary = summary // spreadCheck clears the batch result
            }
            if let mac = assigningMac {
                assigningMac = nil
                if b.failure == nil { scanNames[mac] = nil } // the SET commands applied, even if CONFIG failed
                if transport == .usb { scan() } // the slot column of the old scan is stale now
            }
            return
        }
        batch = b
        sendNextBatchCommand()
        // A send that failed abandoned the command; end the batch, so the form unlocks.
        if pendingCommand == nil, queue.isEmpty {
            b = batch ?? b
            batchSummary = b.summary + " (link lost)"
            batch = nil
            storeCalibrationCheck(applied: b)
            rereadChangedAfterBatch = false
            respreadAfterBatch = false
            assigningMac = nil
            clearCalibration()
        }
    }

    /// Stores the record of the `SET` commands that the panel applied, also when a later `SET` failed: the applied keys
    /// already changed the panel. Only offset keys count; a gain key has no deviation limit, so a gain-only apply stores nothing.
    private func storeCalibrationCheck(applied b: ConfigBatch) {
        defer { pendingCheckApply = nil }
        guard let apply = pendingCheckApply else { return }
        let done = apply.changes.filter { b.applied.contains($0.key) }
        guard !done.isEmpty else { return }
        calibrationChecks.record(applied: done, source: apply.source, argument: apply.argument)
        for sensor in Set(done.compactMap { CalibrationCheckRecord.sensorName(ofKey: $0.key) }) { calibrationCheckResults[sensor] = nil }
        calibrationCheckRecords = calibrationChecks.records()
    }

    /// Reads the stored records. Runs when the calibration view opens.
    func loadCalibrationChecks() { calibrationCheckRecords = calibrationChecks.records() }

    /// The check button of a record: before the wait it shows `Too early: <h> h` and sends nothing; later it sends
    /// the command of the apply again. Runs only on the user's button press.
    func checkCalibration(sensor: String) {
        guard let record = calibrationChecks.record(sensor: sensor) else { calibrationCheckRecords = calibrationChecks.records(); return }
        if let hours = calibrationChecks.status(of: record) { calibrationCheckResults[sensor] = .tooEarly(hours: hours); return }
        guard let cmd = record.command else { return }
        guard consoleConnected, pendingCommand == nil, queue.isEmpty, batch == nil else { message = "Wait for the running command"; return }
        message = nil
        batchSummary = nil
        runningCheck = record
        queue = [cmd]
        sendNext()
    }

    /// Ends a running check without a reply and shows the reason.
    private func endCheck(unavailable text: String) {
        guard let record = runningCheck else { return }
        runningCheck = nil
        calibrationCheckResults[record.sensor] = .unavailable(text)
    }

    /// Ends the running check when `cmd` is its command, so a later user read of the same command is no check reply.
    private func endCheck(ifRunning cmd: ConsoleCommand, unavailable text: String) {
        if runningCheck?.command == cmd { endCheck(unavailable: text) }
    }

    private func finishCalibrationCheck(_ cmd: ConsoleCommand, calib: CalibrationReply? = nil,
                                        spread: SpreadReply? = nil, salt: SaltReply? = nil) {
        guard let record = runningCheck, record.command == cmd else { return }
        runningCheck = nil
        calibrationCheckResults[record.sensor] = CalibrationCheck.evaluate(record, now: calibrationChecks.now, calib: calib, spread: spread, salt: salt)
    }

    private var activeLink: ConsoleLink { transport == .usb ? serial : scanner }

    // The transports call these on the main queue, in order. Run them synchronously, so chunks keep their order.
    nonisolated func linkDidChange(_ link: ConsoleLink, state: String, connected: Bool) {
        MainActor.assumeIsolated {
            guard link === activeLink else { return }
            consoleState = state
            consoleConnected = connected
            if connected, !helpLoaded, pendingCommand == nil, batch == nil {
                helpLoaded = true
                queue.append(contentsOf: [.help, .config]) // the rules and the ble_console level, once for each link
                sendNext()
            }
            if !connected {
                status = nil // the sensor list of a lost link must not feed the slot choice of the next one
                setup?.linkLost(state)
                stopRepeatScan(.linkLost)
                stopSaltWatch(.linkLost)
                scanResult = nil // the slot column of a lost link is stale
                configChanged = nil // the keys of the old panel must not get a Reset button
                panelImage = nil
                rejectsResult = nil
                alertsResult = nil; alertsError = nil // the causes of a lost link belong to the old panel
                receptionResult = nil
                tailResult = nil
                daysResult = nil
                today = nil
                config = nil // the ble_console level of a lost link must not gate SET on the next link
                help = nil; helpLoaded = false
                diagnosticsConfig = nil // the runtime preview needs the schedule of the same link
                draft = [:]
                abandonCommands()
            }
        }
    }

    nonisolated func linkDidReceive(_ link: ConsoleLink, _ data: Data) {
        MainActor.assumeIsolated {
            guard link === activeLink else { return }
            if let cmd = pendingCommand { armTimeout(for: cmd) }
            for reply in assembler.append(data) { handle(reply) }
        }
    }

    private func handle(_ reply: ConsoleReply) {
        guard let cmd = pendingCommand else { return } // an unrequested reply is ignored
        timeout?.cancel()
        pendingCommand = nil
        activeLink.commandDidFinish()
        recordReport(cmd, reply)
        defer {
            advanceSetup(cmd, reply)
            advanceReport()
            startPendingCrashRead()
            if batch != nil { advanceBatch() } else { sendNext() }
        }
        do {
            switch (cmd, reply) {
            case (_, let .corrupt(e)):
                message = "Reply rejected: \(e)"
                endCheck(ifRunning: cmd, unavailable: "Reply rejected")
                if cmd == .alerts { alertsError = message }
                if cmd == .screen { panelImage = nil } // a rejected frame must not stay next to the error
                if cmd == .rejects { rejectsResult = nil }
                if cmd == .alerts { alertsResult = nil }
                if cmd == .reception { receptionResult = nil }
                if cmd == .calibAge { calibAgeResult = nil }
                if cmd == .crash { crashResult = nil; crashError = message }
                if cmd == .configChanged { configChanged = nil }
                if case .tail = cmd { tailResult = nil }
                if case .days = cmd { daysResult = nil }
                if Self.isToday(cmd) { today = nil }
                if case .eventsNewest = cmd { recentEvents = .empty }
                if cmd == .selfTest { selfTestResult = nil; selfTestLines = [] }
                if cmd == .scan { stopRepeatScan(.scanFailed) }
                if Self.isSaltHistory(cmd) { stopSaltWatch(.replyFailed) }
                // A wrong CRC-32 follows a complete frame, so the stream stays in step and the next file may follow.
                // Any other error leaves the stream out of step.
                if case .badCrc = e, case .dump = cmd {} else { queue.removeAll() }
                finishDownload(cmd, text: "rejected: \(e)")
                if case .verify = cmd { finishVerify(cmd, result: .failed("reply rejected")) }
                batch?.receive(status: "ERR CORRUPT")
            case (_, let .status(text)):
                if cmd != .setBegin, cmd != .help { message = text } // ERR to HELP: an old firmware, every button stays active // an ERR to SET BEGIN only selects the single SET lines
                if case .ack = cmd { message = ConsoleCommand.ackMessage(text) }
                if cmd == .ackAll { message = ConsoleCommand.ackMessage(text) }
                if cmd == .identify {
                    message = ConsoleCommand.identifyMessage(text)
                    identifyResult = message
                }
                if case .slotSwap = cmd { message = ConsoleCommand.slotSwapMessage(text) }
                if case .slotReplace = cmd { message = ConsoleCommand.slotReplaceMessage(text) }
                if case .slotAdopt = cmd { message = ConsoleCommand.slotAdoptMessage(text) }
                if cmd == .ntpSync { message = ConsoleCommand.ntpSyncMessage(text) }
                if cmd == .reboot { message = ConsoleCommand.rebootMessage(text) }
                if cmd == .crash { crashResult = nil; crashError = CrashReply.errorMessage(text); message = crashError }
                if cmd == .crashClear { message = CrashReply.clearMessage(text) }
                if cmd == .configRestore { message = ConsoleCommand.configRestoreMessage(text) }
                if cmd == .configBackup {
                    // Only `ERR NO_BACKUP` ends the undo; any other error keeps the old confirmation text.
                    let preview = UndoPreview.from(status: text)
                    undoPreview = preview
                    message = preview.opensConfirmation ? nil : ConsoleCommand.configRestoreMessage(text)
                    showingUndoConfigAlert = preview.opensConfirmation
                }
                if case .slotReplace = cmd { undoPreview = nil } // the write made a new backup
                if case .slotAdopt = cmd { undoPreview = nil }
                // A file that the card no longer holds (log retention) does not stop the other files.
                var keepQueue = false
                var saltRetry: ConsoleCommand?
                var todayRetry: ConsoleCommand?
                if case .dump = cmd {
                    // ERR READ_FAILED follows a complete frame of padded bytes, so the stream stays in step too.
                    keepQueue = text == "ERR NOT_FOUND" || text == "ERR READ_FAILED"
                    if !keepQueue { queue.removeAll() }
                    finishDownload(cmd, text: text)
                }
                if cmd == .list { archiveFiles = [] }
                if case .verify = cmd {
                    // ERR NO_FILE and ERR READ_FAILED end one file only; another error (NO_CARD, NOT_OVER_BLE) ends the run.
                    keepQueue = !VerifyReply.errorEndsRun(text) // the generic ERR rule below keeps the queue then
                    if !keepQueue { queue.removeAll() }
                    finishVerify(cmd, result: .failed(text))
                }
                // A failed check keeps the proposals and the salt reading of the user.
                let wasCheck = runningCheck?.command == cmd
                if let record = runningCheck, wasCheck {
                    runningCheck = nil
                    calibrationCheckResults[record.sensor] = .unavailable(text)
                }
                if case .calib = cmd, !wasCheck { calibration = nil }
                if case .salt = cmd, !wasCheck { salt = nil }
                if case .saltMagnesium = cmd { saltMagnesium = nil }
                if case .batteryCal = cmd {
                    batteryCal = nil
                    message = BatteryCalReply.errorMessage(text)
                }
                if cmd == .spreadQuick, !wasCheck {
                    spread = nil
                    if let text = ConsoleCommand.spreadQuickErrorMessage(text: text) { message = text }
                }
                if case let .spread(hours) = cmd, !wasCheck {
                    spread = nil
                    if let text = ConsoleCommand.spreadErrorMessage(hours: hours, text: text) { message = text }
                }
                if Self.isToday(cmd) { today = nil; message = TodayReply.message(text) }
                if cmd == .today { todayKeepOnly = nil } // a failed fallback read ends the filter
                if let retry = TodayReply.retryAfterError(cmd, text: text), case let .todaySensor(n) = cmd {
                    todayRetry = retry // older firmware: send TODAY and keep only the row of the room
                    todayKeepOnly = n
                    message = "Older firmware: reading all rooms"
                }
                if case let .frsi(_, _, hours) = cmd {
                    let result = FrsiReply.statusResult(text, hours: hours) // ERR LOW_DELTA and ERR NO_OUTDOOR are results
                    frsi = result.reply
                    message = result.message
                }
                if cmd == .screen { panelImage = nil } // ERR NO_FRAME must not leave an old image
                if cmd == .rejects { rejectsResult = nil }
                if cmd == .reception { receptionResult = nil }
                if cmd == .calibAge { calibAgeResult = nil }
                if cmd == .alerts { alertsResult = nil; alertsError = AlertsReply.errorText(text); message = alertsError }
                if cmd == .configChanged { configChanged = nil }
                if case .tail = cmd { tailResult = nil; message = TailReply.message(text) }
                if case .days = cmd { daysResult = nil; message = DaysReply.message(text) }
                if case .eventsNewest = cmd { recentEvents = .empty }
                if cmd == .selfTest { selfTestResult = nil; selfTestLines = [] }
                if cmd == .scan { scanResult = nil } // ERR SCAN_FAILED must not leave the rows of an old scan
                if cmd == .scan, text.hasPrefix("ERR") { stopRepeatScan(.scanFailed) }
                if let retry = saltProgress.retryAfterError(cmd, text: text, sensor: saltWatchSensor) {
                    saltRetry = retry // older firmware: repeat the tick with HISTORY N
                    message = "Older firmware: reading the full HISTORY"
                } else if Self.isSaltHistory(cmd), text.hasPrefix("ERR") { stopSaltWatch(.replyFailed) }
                if case .set = cmd { configChanged = nil; undoPreview = nil } // any SET (form, assistant, calibration) makes the list old
                if cmd == .setCommit { configChanged = nil; undoPreview = nil }
                batch?.receive(status: text)
                if text.hasPrefix("ERR"), !keepQueue { queue.removeAll() }
                if let retry = todayRetry { queue = [retry] }
                if let retry = saltRetry { queue = [retry] } // like the other ERR paths, the queue holds only the retry
                // A failed ACK still reads STATUS, so the row follows the panel (the alert may have cleared).
                if case .ack = cmd, text.hasPrefix("ERR") { queue = [.status] }
                if cmd == .ackAll, text.hasPrefix("ERR") { queue = [.status] }
                if cmd == .time || text.hasPrefix("TIME ") || text == "TIME" {
                    if let t = try? TimeReply.parse(text) {
                        panelTime = t
                        panelOffsetSeconds = PanelClock.offsetSeconds(panelTime: t, macDate: Date())
                    }
                }
                if case .beep = cmd { lastChimeResult = text }
                if case .pattern = cmd { lastPatternResult = text }
            case let (.time, .frame(lines)):
                let t = try TimeReply.parse(lines: lines)
                panelTime = t
                panelOffsetSeconds = PanelClock.offsetSeconds(panelTime: t, macDate: Date())
            case let (.status, .frame(lines)):
                diagnostics = nil // a bad reply must not leave the values of an older reply
                diagnosticsConfig = nil
                let parsed = try StatusReply.parse(lines: lines)
                status = parsed
                diagnostics = try DiagnosticsReply.parse(status: parsed)
                diagnosticsConfig = config?.values
                checkWindowLatchNotifications(diagnostics?.latch)
                checkDryNotifications(diagnostics?.latch)
                checkDriftNotifications(diagnostics?.latch)
                checkStuckNotifications(diagnostics?.latch)
                checkHeatNotifications(diagnostics?.latch)
                checkReceptionNotifications(diagnostics?.latch)
                checkResetNotification(diagnostics?.reset)
            case let (.version, .frame(lines)):
                version = nil
                version = try VersionReply.parse(lines: lines)
                calibrationReadLog.record(.version, at: Date())
            case let (.history, .frame(lines)): history = try HistoryReply.parse(lines: lines)
            case let (.historySensor(n), .frame(lines)), let (.historySensorHours(n, _), .frame(lines)):
                // The watch reads its own reply; the shared history rows stay as they are.
                saltProgress.record(rows: try HistoryReply.parse(lines: lines), sensor: n)
                if !saltProgress.isRunning { stopSaltWatch(saltProgress.stopReason ?? .timeout) }
            case let (.week, .frame(lines)):
                week = [] // a reply that fails to parse must not leave the old rows
                week = try WeekReply.parse(lines: lines)
            case let (.events, .frame(lines)):
                events = try EventsReply.parse(lines: lines)
                jumpAdviceApplied = false
                checkWindowNotifications(events)
            case let (.eventsNewest, .frame(lines)):
                recentEvents = .empty // a reply that fails to parse must not leave the old lines
                recentEvents = RecentEvents.make(rows: try EventsReply.parse(lines: lines), config: lastConfig)
            case let (.config, .frame(lines)):
                batch?.receiveFrame()
                config = try ConfigReply.parse(lines: lines)
                lastConfig = config
                undoPreview = nil // the files may have changed since the last `CONFIG BACKUP`
                if batch != nil { draft = [:]; if alertLimitsBatchRunning { alertLimitEdits = [:]; alertLimitsBatchRunning = false } } // the panel state replaces the edits
            case let (.configChanged, .frame(lines)):
                configChanged = nil // a reply that fails to parse must not leave the old keys
                configChanged = try ConfigChangedReply.parse(lines: lines)
                calibrationReadLog.record(.configChanged, at: Date())
            case (.configChanged, .file): message = "Unexpected file reply"
            case let (.configBackup, .frame(lines)):
                let preview = UndoPreview.from(lines: lines)
                undoPreview = preview
                message = preview == .nothingToUndo ? "Backup equals config.ini, nothing to undo" : nil
                showingUndoConfigAlert = preview.opensConfirmation
            case (.configBackup, .file): message = "Unexpected file reply"
            case let (.rejects, .frame(lines)):
                rejectsResult = nil // a reply that fails to parse must not leave the old rows
                rejectsResult = try RejectsReply.parse(lines: lines)
            case (.rejects, .file): message = "Unexpected file reply"
            case let (.alerts, .frame(lines)):
                alertsResult = nil // a reply that fails to parse must not leave the old rows
                alertsError = "Unreadable ALERTS reply"
                alertsResult = try AlertsReply.parse(lines: lines)
                alertsError = nil
            case (.alerts, .file): message = "Unexpected file reply"; alertsError = message
            case let (.reception, .frame(lines)):
                receptionResult = nil // a reply that fails to parse must not leave the old rows
                receptionResult = try ReceptionReply.parse(lines: lines)
            case (.reception, .file): message = "Unexpected file reply"
            case let (.crash, .frame(lines)):
                crashResult = nil // a reply that fails to parse must not leave the old record
                crashError = nil
                crashResult = try CrashReply.parse(lines: lines)
            case (.crash, .file): message = "Unexpected file reply"
            case let (.calibAge, .frame(lines)):
                calibAgeResult = nil // a reply that fails to parse must not leave the old rows
                calibAgeResult = try CalibrationAgeReply.parse(lines: lines)
                calibrationReadLog.record(.calibAge, at: Date())
                if let r = calibAgeResult { checkCalibrationAgeNotifications(r); updateWidgetCalibration(r) }
            case (.calibAge, .file): message = "Unexpected file reply"
            case let (.tail, .frame(lines)):
                tailResult = nil // a reply that fails to parse must not leave the old rows
                tailResult = try TailReply.parse(lines: lines)
            case (.tail, .file): message = "Unexpected file reply"
            case let (.days, .frame(lines)):
                daysResult = nil // a reply that fails to parse must not leave the old rows
                daysResult = try DaysReply.parse(lines: lines)
            case (.days, .file): message = "Unexpected file reply"
            case let (.help, .frame(lines)):
                help = try? HelpReply.parse(lines: lines) // an unreadable reply keeps every button active
            case (.help, .file): message = "Unexpected file reply"
            case let (.selfTest, .frame(lines)):
                selfTestResult = nil // a reply that fails to parse must not leave an old result
                selfTestLines = []
                selfTestResult = try SelfTestReply.parse(lines: lines)
                selfTestLines = lines
            case let (.scan, .frame(lines)):
                scanResult = nil // a reply that fails to parse must not leave the old rows
                scanResult = try ScanReply.parse(lines: lines)
                if let scanResult { scanSeries.record(scanResult) }
            case let (.screen, .file(name, bytes)):
                panelImage = nil // a frame that fails to decode must not leave the old image
                guard name == PanelImage.fileName else { message = "Unexpected file \(name)"; break }
                panelImage = try PanelImage.decode(bytes)
            case (.screen, .frame): message = "Unexpected frame reply"
            case let (.calib, .frame(lines)):
                // The assistant reads its own CALIB reply; the shared calibration view must not show it.
                if setup?.pending == cmd {
                    // A check of the same command ends here too, so it never waits for a later reply.
                    if runningCheck?.command == cmd, let parsed = try? CalibrationReply.parse(lines: lines) { finishCalibrationCheck(cmd, calib: parsed) }
                    break
                }
                let parsed = try CalibrationReply.parse(lines: lines)
                // A check reply only gives the verdict; the proposals and the selection of the user stay.
                if runningCheck?.command == cmd { finishCalibrationCheck(cmd, calib: parsed); break }
                calibration = nil
                calibration = parsed
                calibrationSelection = Set(parsed.proposals.map(\.key))
            case let (.salt, .frame(lines)):
                let parsed = try SaltReply.parse(lines: lines)
                if runningCheck?.command == cmd { finishCalibrationCheck(cmd, salt: parsed); break }
                salt = nil
                salt = parsed
                calibrationReadLog.record(.salt, at: Date())
            case let (.batteryCal, .frame(lines)):
                batteryCal = nil // a reply that fails to parse must not leave the old proposal
                batteryCal = try BatteryCalReply.parse(lines: lines)
            case let (.saltMagnesium, .frame(lines)):
                saltMagnesium = nil
                saltMagnesium = try SaltReply.parse(lines: lines)
                calibrationReadLog.record(.saltMagnesium, at: Date())
            case let (.today, .frame(lines)), let (.todaySensor, .frame(lines)):
                today = nil // a reply that fails to parse must not leave the old rows
                today = TodayReply.keepOnly(try TodayReply.parse(lines: lines), sensor: todayKeepOnly)
                if todayKeepOnly != nil { message = nil } // the fallback notice is no error after a good read
            case (.today, .file), (.todaySensor, .file): message = "Unexpected file reply"
            case let (.spread, .frame(lines)), let (.spreadQuick, .frame(lines)):
                let parsed = try SpreadReply.parse(lines: lines)
                if runningCheck?.command == cmd { finishCalibrationCheck(cmd, spread: parsed); break }
                spread = nil
                spread = parsed
                calibrationReadLog.record(.spread, at: Date())
            case let (.frsi, .frame(lines)):
                frsi = nil
                frsi = try FrsiReply.parse(lines: lines)
            case let (.list, .frame(lines)):
                archiveFiles = []
                archiveFiles = try ListReply.parse(lines: lines)
                archiveSummary = "\(archiveFiles.count) file(s) on the card"
                selectNewArchiveFiles()
            case let (.verify(name), .frame(lines)):
                let reply = try VerifyReply.parse(lines: lines)
                guard reply.name == name else { throw ParseError.badLine(lines.first ?? "") }
                finishVerify(cmd, result: .done(reply))
            case (.verify, _):
                queue.removeAll()
                finishVerify(cmd, result: .failed("unexpected reply"))
            case let (.dump(name), .file(gotName, bytes)):
                guard gotName == name, let folder = downloadFolder else {
                    queue.removeAll()
                    finishDownload(cmd, text: "unexpected file \(gotName)")
                    break
                }
                do {
                    try LogArchive.store(bytes, name: name, in: folder)
                    downloadStats.saved += 1
                    finishDownload(cmd, text: nil)
                } catch {
                    queue.removeAll()
                    finishDownload(cmd, text: "not saved: \(error.localizedDescription)")
                }
            case (_, .file):
                message = "Unexpected file reply"
                endCheck(ifRunning: cmd, unavailable: "Unexpected file reply")
            case (.list, _): message = "Unexpected reply"
            case (.dump, _):
                queue.removeAll()
                finishDownload(cmd, text: "unexpected reply")
            case (.set, .frame), (.setBegin, .frame), (.setCommit, .frame), (.setAbort, .frame): batch?.receive(status: "ERR UNEXPECTED_REPLY")
            // Each other command ends with a status line; a frame (or, before this case, a file) is not expected. A `default` keeps the
            // tuple switch small enough for the compiler to check (one more explicit pair made it time out).
            default:
                message = "Unexpected frame reply"
            }
        } catch {
            message = "Reply not understood: \(error)"
            if case .verify = cmd { queue.removeAll(); finishVerify(cmd, result: .failed("reply not understood")) } // a skewed reply leaves the stream out of step
            if let record = runningCheck, record.command == cmd {
                runningCheck = nil
                calibrationCheckResults[record.sensor] = .unavailable("Reply not understood")
            }
            if cmd == .scan { stopRepeatScan(.scanFailed) }
            if Self.isSaltHistory(cmd) { stopSaltWatch(.replyFailed) }
        }
    }

    /// Reads the months of the archive folder and shows the newest one (local files only).
    /// `ArchiveView.chooseFolder` hides the charts when the folder changes, so `archiveFolder` is also the download folder.
    func showClimateCharts() {
        guard let folder = archiveFolder else { return }
        climateMonths = ClimateLog.availableMonths(in: folder)
        selectClimateMonth(climateMonths.contains(climateMonth) ? climateMonth : climateMonths.last ?? "")
    }

    func selectClimateMonth(_ month: String) {
        climateMonth = month
        guard let folder = archiveFolder, !month.isEmpty else {
            climateData = ClimateFolder(rows: [], failedFiles: [])
            climateForecastRows = []
            return
        }
        let current = ClimateLog.load(from: folder, month: month)
        climateData = current
        let earlier = [2, 1].compactMap { ClimateLog.earlierMonth(month, by: $0) }.filter(climateMonths.contains)
        climateForecastRows = earlier.flatMap { ClimateLog.load(from: folder, month: $0).rows } + current.rows
        updateWidgetForecast(rows: climateForecastRows)
    }

    func hideClimateCharts() {
        climateMonths = []
        climateData = nil
        climateForecastRows = []
    }

    private static func loadInitialConfig() -> ConfigReply? {
        let candidates = [
            URL(fileURLWithPath: "docs/config.ini"),
            URL(fileURLWithPath: "../docs/config.ini"),
            URL(fileURLWithPath: "../../docs/config.ini"),
            Bundle.main.url(forResource: "config", withExtension: "ini")
        ].compactMap { $0 }
        for url in candidates {
            if let data = try? Data(contentsOf: url),
               let parsed = try? ConfigBackup.parse(data) {
                return ConfigReply(
                    values: parsed.values,
                    keys: ConfigSchema.entries.map(\.key),
                    source: "FILE",
                    rejectedLines: parsed.rejected.map(\.line)
                )
            }
        }
        return nil
    }
}
