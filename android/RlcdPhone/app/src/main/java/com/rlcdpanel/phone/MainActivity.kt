package com.rlcdpanel.phone
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rlcdpanel.phone.console.BleConsoleClient
import com.rlcdpanel.phone.finder.FoundSensor
import com.rlcdpanel.phone.finder.SensorFinderList
import com.rlcdpanel.phone.protocol.SetupAssistant
import com.rlcdpanel.phone.finder.SensorFinderScanner
import com.rlcdpanel.phone.finder.SignalSeries
import com.rlcdpanel.phone.finder.SlotAssignment
import com.rlcdpanel.phone.protocol.AckCommand
import com.rlcdpanel.phone.protocol.BatteryForecast
import com.rlcdpanel.phone.protocol.TailRow
import com.rlcdpanel.phone.widget.ClimateWidget
import com.rlcdpanel.phone.widget.ClimateWidgetModel
import com.rlcdpanel.phone.widget.WidgetSnapshotStore
import androidx.glance.appwidget.updateAll
import com.rlcdpanel.phone.protocol.AlertLimits
import com.rlcdpanel.phone.protocol.ConfigChangedReply
import com.rlcdpanel.phone.protocol.ConfigBackupReply
import com.rlcdpanel.phone.protocol.ConfigRestore
import com.rlcdpanel.phone.protocol.UndoPreview
import com.rlcdpanel.phone.protocol.ConfigProfileStorage
import com.rlcdpanel.phone.protocol.ConfigProfileStore
import com.rlcdpanel.phone.protocol.ConfigSchema
import com.rlcdpanel.phone.protocol.CalibrationAgeReply
import com.rlcdpanel.phone.protocol.CalibrationReadLog
import com.rlcdpanel.phone.protocol.CalibrationReport
import com.rlcdpanel.phone.service.AgeNoticePrefs
import com.rlcdpanel.phone.service.CalibrationAgeNotice
import com.rlcdpanel.phone.protocol.BatteryCalCommand
import com.rlcdpanel.phone.protocol.BatteryCalReply
import com.rlcdpanel.phone.protocol.BatteryCalText
import com.rlcdpanel.phone.protocol.CalibrationBatch
import com.rlcdpanel.phone.protocol.CalibrationCheck
import com.rlcdpanel.phone.protocol.CalibrationCheckRecord
import com.rlcdpanel.phone.protocol.CalibrationCheckResult
import com.rlcdpanel.phone.protocol.CalibrationCheckStore
import com.rlcdpanel.phone.protocol.CheckPrefs
import com.rlcdpanel.phone.protocol.ChimeCommand
import com.rlcdpanel.phone.protocol.ChimeText
import com.rlcdpanel.phone.protocol.CalibrationProposal
import com.rlcdpanel.phone.protocol.CalibrationReply
import com.rlcdpanel.phone.protocol.CalibrationSensors
import com.rlcdpanel.phone.protocol.FrsiCommand
import com.rlcdpanel.phone.protocol.FrsiReply
import com.rlcdpanel.phone.protocol.FrsiText
import com.rlcdpanel.phone.protocol.SaltCommand
import com.rlcdpanel.phone.protocol.SaltProgress
import com.rlcdpanel.phone.protocol.SpreadCommand
import com.rlcdpanel.phone.protocol.SpreadReply
import com.rlcdpanel.phone.protocol.SaltReply
import com.rlcdpanel.phone.protocol.SaltText
import com.rlcdpanel.phone.protocol.TwoPointCalibration
import com.rlcdpanel.phone.protocol.ConsoleReply
import com.rlcdpanel.phone.protocol.SlotAdoptCommand
import com.rlcdpanel.phone.protocol.SlotConfig
import com.rlcdpanel.phone.protocol.PanelClock
import com.rlcdpanel.phone.protocol.ParseException
import com.rlcdpanel.phone.protocol.SensorHealth
import com.rlcdpanel.phone.protocol.StatusReply
import com.rlcdpanel.phone.protocol.ConfigBackup
import com.rlcdpanel.phone.protocol.ConfigBackupException
import com.rlcdpanel.phone.protocol.ConfigCache
import com.rlcdpanel.phone.protocol.ConfigRestorePlan
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.TelemetryFrame
import com.rlcdpanel.phone.protocol.HistoryRange
import com.rlcdpanel.phone.protocol.CellVisibility
import com.rlcdpanel.phone.protocol.TelemetryHistory
import com.rlcdpanel.phone.protocol.DriftWatch
import com.rlcdpanel.phone.protocol.StuckWatch
import com.rlcdpanel.phone.protocol.HeatWatch
import com.rlcdpanel.phone.protocol.CrashReply
import com.rlcdpanel.phone.protocol.ResetWatch
import com.rlcdpanel.phone.protocol.DryWatch
import com.rlcdpanel.phone.protocol.WallText
import com.rlcdpanel.phone.protocol.DiagnosticsReport
import com.rlcdpanel.phone.protocol.EventCsv
import com.rlcdpanel.phone.protocol.ReceptionNotice
import com.rlcdpanel.phone.protocol.RejectsLog
import com.rlcdpanel.phone.protocol.AlertCausesState
import com.rlcdpanel.phone.protocol.EventRow
import com.rlcdpanel.phone.protocol.EventsReply
import com.rlcdpanel.phone.protocol.JumpAdvice
import com.rlcdpanel.phone.protocol.RejectsReply
import com.rlcdpanel.phone.protocol.RtcTrimReply
import com.rlcdpanel.phone.protocol.VersionReply
import com.rlcdpanel.phone.protocol.ReceptionReply
import com.rlcdpanel.phone.protocol.SelfTestReply
import com.rlcdpanel.phone.protocol.DaysReply
import com.rlcdpanel.phone.protocol.DaysRow
import com.rlcdpanel.phone.protocol.TailCommand
import com.rlcdpanel.phone.protocol.TailReply
import com.rlcdpanel.phone.protocol.TodayCommand
import com.rlcdpanel.phone.protocol.TodayReply
import com.rlcdpanel.phone.protocol.WeekCsv
import com.rlcdpanel.phone.protocol.WeekReply
import com.rlcdpanel.phone.protocol.WeekRow
import com.rlcdpanel.phone.protocol.HistoryCommand
import com.rlcdpanel.phone.protocol.HelpReply
import com.rlcdpanel.phone.protocol.HistoryReply
import com.rlcdpanel.phone.ventilation.OutdoorClimate
import com.rlcdpanel.phone.ventilation.OutdoorDefault
import com.rlcdpanel.phone.ventilation.LocationInput
import com.rlcdpanel.phone.ventilation.OutdoorLocation
import com.rlcdpanel.phone.ventilation.OutdoorLocationStore
import com.rlcdpanel.phone.ventilation.SharedLocationPrefs
import com.rlcdpanel.phone.ventilation.toSource
import com.rlcdpanel.phone.ventilation.OutdoorResolver
import com.rlcdpanel.phone.ventilation.OutdoorSource
import com.rlcdpanel.phone.ventilation.OutdoorWeatherService
import com.rlcdpanel.phone.ventilation.VentilationAction
import com.rlcdpanel.phone.ventilation.VentilationGuide
import com.rlcdpanel.phone.protocol.WallWatch
import com.rlcdpanel.phone.protocol.WindowWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RoomVentilationState(
    val isVentilating: Boolean = false,
    val startMillis: Long? = null
)

class MainActivity : ComponentActivity() {

    private var nowMillis by mutableLongStateOf(System.currentTimeMillis())

    private var outdoorSource by mutableStateOf<OutdoorSource>(OutdoorSource.OpenMeteo())
    private var openMeteoClimate by mutableStateOf<OutdoorClimate?>(null)
    private var outdoorLocation by mutableStateOf(OutdoorLocation())
    // Place of the cached reading; a changed place drops the reading.
    private var openMeteoLocation by mutableStateOf<OutdoorLocation?>(null)
    private var showLocationDialog by mutableStateOf(false)
    private lateinit var locationStore: OutdoorLocationStore
    private var focusedRoomIndex by mutableIntStateOf(0)

    private var roomStates by mutableStateOf<Map<Int, RoomVentilationState>>(emptyMap())
    private val lastObservedAktionen = mutableMapOf<Int, VentilationAction>()
    private val wallWatch = WallWatch()
    private val windowWatch = WindowWatch()
    private val driftWatch = DriftWatch()
    private val stuckWatch = StuckWatch()
    private val heatWatch = HeatWatch()
    private val resetWatch = ResetWatch()
    private val dryWatch = DryWatch()
    private val receptionNotice = ReceptionNotice()
    private var panelConfigBase by mutableStateOf(PanelConfig())

    /** The panel config. Each assignment keeps the live `ble_console` level of the console session, not the cached `CONFIG` level. */
    private var panelConfig: PanelConfig
        get() = panelConfigBase
        set(value) {
            panelConfigBase = HelpReply.applyLevel(value, if (this::consoleClient.isInitialized) consoleClient.bleConsoleLevel else null)
            applyConfiguredOutdoor(panelConfigBase)
        }

    /** `outdoor_slot` of the last applied config; null before the first config. Not persisted: a restart re-applies the default. */
    private var configuredOutdoorSlot: Int? = null

    /** The configured `outdoor_slot` is the default outdoor source; a manual cycle stays until the key changes. */
    private fun applyConfiguredOutdoor(config: PanelConfig) {
        // An empty config (no cache, file or asset) carries no outdoor_slot: keep the current source.
        if (config.values.isEmpty()) return
        val next = OutdoorDefault.reconcile(config, configuredOutdoorSlot, outdoorSource, outdoorLocation.toSource())
        configuredOutdoorSlot = OutdoorDefault.configuredSlot(config)
        if (next != outdoorSource) {
            outdoorSource = next
            if (next is OutdoorSource.OpenMeteo) fetchWeatherIfNeeded()
        }
    }

    /** True when the live `ble_console` level and the `HELP` rules of the panel accept [line] (a write command). */
    private fun writeAllowed(line: String = "SET"): Boolean =
        panelConfig.canWrite && HelpReply.availability(consoleClient.help, line, panelConfig.bleConsole).isAvailable

    private var pendingConsoleCommand = CONSOLE_STATUS
    private var notificationPermissionAsked = false
    private var scanPermissionDenied = false
    private var weatherJob: Job? = null

    private lateinit var consoleClient: BleConsoleClient
    private var showHealth by mutableStateOf(false)
    private var showHistory by mutableStateOf(false)
    private var showCalib by mutableStateOf(false)
    private var showBackup by mutableStateOf(false)
    private var backupState by mutableStateOf(ConfigBackupState())
    private var backupLoadJob: Job? = null
    private var showWeek by mutableStateOf(false)
    private var showToday by mutableStateOf(false)
    private var showPanelPreview by mutableStateOf(false)
    private var todayState by mutableStateOf(TodayState())
    private var showTail by mutableStateOf(false)
    private var showDays by mutableStateOf(false)
    private var panelHistory by mutableStateOf(PanelHistoryState())
    private var showPanelHistory by mutableStateOf(false)
    private var showEvents by mutableStateOf(false)
    private var eventState by mutableStateOf(EventLogState())
    private var recentEventState by mutableStateOf(EventLogState())
    private var alertCausesState by mutableStateOf(AlertCausesState())
    /** True while the permission prompt belongs to the alarm card, so the prompt marks that card and not `Recent events`. */
    private var alertCausesPending = false
    private var showFinder by mutableStateOf(false)
    private var showSetup by mutableStateOf(false)
    private var setupState by mutableStateOf(SetupState())
    private val setupAssistant = SetupAssistant()
    /** Counts up on restart, close and stop. A callback of an older session does nothing. */
    private var setupSession = 0
    private var showChime by mutableStateOf(false)
    private var showSlots by mutableStateOf(false)
    private var showAlertLimits by mutableStateOf(false)
    private var showConfigEditor by mutableStateOf(false)
    private var showRejects by mutableStateOf(false)
    private var clockState by mutableStateOf(ClockState())
    private var rtcTrimState by mutableStateOf(RtcTrimState())
    private var versionState by mutableStateOf(VersionState())
    private var crashState by mutableStateOf(CrashState())
    /** True after a reset notice: the next health read sends `CRASH`. */
    private var crashReadPending = false
    private var selfTestState by mutableStateOf(SelfTestRunState())
    private var receptionState by mutableStateOf(ReceptionStripState())
    private var rejectsState by mutableStateOf(RejectsState())
    /** The last good `REJECTS` reply; stays after the rejects screen closes. */
    private var lastRejects: RejectsLog? = null
    private var slotState by mutableStateOf(SlotConfigState())
    private var alertLimitState by mutableStateOf(AlertLimitState())
    private var configEditorState by mutableStateOf(ConfigEditorState())
    private var chimeState by mutableStateOf(ChimeState())
    private var finderState by mutableStateOf(SensorFinderState())
    private val finderList = SensorFinderList()
    private var finderScanner: SensorFinderScanner? = null
    private val finderSeries = SignalSeries { android.os.SystemClock.elapsedRealtime() }
    private var finderTicker: Job? = null
    private var weekState by mutableStateOf(WeekState())
    private var tailState by mutableStateOf(TailState())
    private var daysState by mutableStateOf(DaysState())
    private var daysRows by mutableStateOf(DaysReply.CHOICES.last())
    private var daysSensor by mutableStateOf(0)
    private var daysStored by mutableStateOf<List<DaysRow>>(emptyList())
    private var tailRows by mutableStateOf(TailCommand.CHOICES.first())
    private var calibState by mutableStateOf(CalibrationState())
    /** Time of the last good read of each part of the calibration report. */
    private val calibReadLog = CalibrationReadLog()
    private var pendingConsoleAction: (() -> Unit)? = null
    private var healthState by mutableStateOf(SensorHealthState())
    private var configState by mutableStateOf(ConfigReadState())
    // Kept after the health screen closes, so the dashboard tiles keep their protocol badges.
    private var sourceBadges by mutableStateOf<Map<Int, String>>(emptyMap())
    private lateinit var prefs: SharedPreferences
    private lateinit var calibChecks: CalibrationCheckStore
    private lateinit var profileStore: ConfigProfileStore

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // Notifications are optional. Only the scan permissions block the BLE scan.
        val scanGranted = grants.isNotEmpty() &&
            grants.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it } &&
            BleScanService.hasScanPermission(this)
        if (scanGranted) {
            scanPermissionDenied = false
            startBleScan()
        } else {
            scanPermissionDenied = true
            BleScanService.updateStatusMessage("Bluetooth-Berechtigung fehlt")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("rlcd_ventilation_prefs", Context.MODE_PRIVATE)
        locationStore = OutdoorLocationStore(
            SharedLocationPrefs(getSharedPreferences(OutdoorLocationStore.PREFS_NAME, Context.MODE_PRIVATE))
        )
        outdoorLocation = locationStore.load()
        val checkPrefs = getSharedPreferences(CalibrationCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
        calibChecks = CalibrationCheckStore(object : CheckPrefs {
            override fun getString(key: String): String? = checkPrefs.getString(key, null)
            override fun putString(key: String, value: String?) { checkPrefs.edit().putString(key, value).apply() }
        }, System::currentTimeMillis)
        calibState = calibState.copy(checks = calibChecks.records())
        val ageNoticePrefs = getSharedPreferences(CalibrationAgeNotice.PREFS_NAME, Context.MODE_PRIVATE)
        calibAgeNotice = CalibrationAgeNotice(object : AgeNoticePrefs {
            override fun getLong(key: String): Long? = if (ageNoticePrefs.contains(key)) ageNoticePrefs.getLong(key, 0L) else null
            override fun putLong(key: String, value: Long) { ageNoticePrefs.edit().putLong(key, value).apply() }
        }, System::currentTimeMillis)
        val profilePrefs = getSharedPreferences("rlcd_config_profiles", Context.MODE_PRIVATE)
        profileStore = ConfigProfileStore(object : ConfigProfileStorage {
            override fun read(): String? = profilePrefs.getString("profiles", null)
            override fun write(text: String) { profilePrefs.edit().putString("profiles", text).apply() }
        })
        outdoorSource = outdoorLocation.toSource()
        panelConfig = PanelConfig.load(this)
        configState = ConfigReadState(info = ConfigCache.info(filesDir))
        createNotificationChannel()
        restoreRoomStates()

        consoleClient = BleConsoleClient(this, readSession = true)
        // HELP and CONFIG ble_console run once per console session: canWrite follows the live level, not the cached CONFIG.
        consoleClient.onSession = { _, _ -> panelConfig = panelConfig }

        // Fetch Open-Meteo weather every 15 minutes while the activity is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    fetchWeatherIfNeeded()
                    delay(15 * 60 * 1000L)
                }
            }
        }

        // Tick the clock once a second while the activity is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    nowMillis = System.currentTimeMillis()
                    delay(1000L)
                }
            }
        }

        setContent {
            val snapshot by BleScanService.snapshot.collectAsState()
            val knownSlots by BleScanService.seenValidSlots.collectAsState()
            val isScanning by BleScanService.isScanning.collectAsState()
            val statusMessage by BleScanService.statusMessage.collectAsState()

            // Check for wall humidity notifications on each new fresh telemetry frame
            LaunchedEffect(snapshot) {
                val snap = snapshot ?: return@LaunchedEffect
                if (!OutdoorResolver.isFrameFresh(snap.receivedAtMillis, System.currentTimeMillis())) return@LaunchedEffect
                checkWallNotifications(snap.frame)
            }

            if (showHistory) {
                val history by BleScanService.history.collectAsState()
                HistoryScreen(
                    history = history,
                    panelConfig = panelConfig,
                    nowMillis = nowMillis,
                    panel = panelHistory,
                    showPanel = showPanelHistory,
                    onReadPanel = { withConsolePermission { readPanelHistory(null) } },
                    onReadSensor = { sensor -> withConsolePermission { readPanelHistory(sensor) } },
                    onLocal = { showPanelHistory = false },
                    onShare = { range -> shareHistoryCsv(history, range) },
                    onBack = { closePanelHistory() }
                )
                BackHandler { closePanelHistory() }
                return@setContent
            }
            if (showEvents) {
                EventLogScreen(
                    state = eventState,
                    onRead = { withConsolePermission { readEvents() } },
                    onShare = { shareEventsCsv(eventState.rows) },
                    onBack = { closeEvents() }
                )
                BackHandler { closeEvents() }
                return@setContent
            }
            if (showWeek) {
                WeekScreen(
                    state = weekState,
                    panelConfig = panelConfig,
                    onRead = { withConsolePermission { readWeek() } },
                    onShare = { shareWeekCsv(weekState.rows) },
                    onBack = { closeWeek() }
                )
                BackHandler { closeWeek() }
                return@setContent
            }
            if (showPanelPreview) {
                PanelPreviewScreen(
                    frame = snapshot?.frame,
                    receivedAtMillis = snapshot?.receivedAtMillis,
                    nowMillis = nowMillis,
                    panelConfig = panelConfig,
                    latch = healthState.status?.latch,
                    onBack = { showPanelPreview = false }
                )
                BackHandler { showPanelPreview = false }
                return@setContent
            }
            if (showToday) {
                TodayScreen(
                    state = todayState,
                    roomNames = panelConfig.tileNames,
                    onSelect = { sensor -> if (!todayState.isReading) todayState = TodayState(sensor = sensor) },
                    onRead = { withConsolePermission { readToday() } },
                    onBack = { closeToday() }
                )
                BackHandler { closeToday() }
                return@setContent
            }
            if (showDays) {
                DaysScreen(
                    state = daysState,
                    selectedRows = daysRows,
                    selectedSensor = daysSensor,
                    panelConfig = panelConfig,
                    storedRows = daysStored,
                    onSelectRows = { daysRows = it },
                    onSelectSensor = { daysSensor = it },
                    onRead = { withConsolePermission { readDays() } },
                    onShare = { shareDaysCsv(daysState.rows) },
                    onBack = { closeDays() }
                )
                BackHandler { closeDays() }
                return@setContent
            }
            if (showTail) {
                TailScreen(
                    state = tailState,
                    selectedRows = tailRows,
                    panelConfig = panelConfig,
                    onSelectRows = { tailRows = it },
                    onRead = { withConsolePermission { readTail() } },
                    onBack = { closeTail() }
                )
                BackHandler { closeTail() }
                return@setContent
            }
            if (showBackup) {
                ConfigBackupScreen(
                    state = backupState,
                    hasConfig = configState.info != null,
                    consoleWritable = panelConfig.canWrite,
                    onSave = { withConsolePermission { saveBackup() } },
                    onPickFile = { pickBackupFile() },
                    onRestore = { withConsolePermission { applyBackup() } },
                    onRequestUndo = { withConsolePermission { requestUndoPreview() } },
                    onUndo = { withConsolePermission { undoLastConfigChange() } },
                    onCancelUndo = { backupState = backupState.copy(confirmingUndo = false) },
                    onBack = { closeBackup() }
                )
                BackHandler { closeBackup() }
                return@setContent
            }
            if (showCalib) {
                CalibrationScreen(
                    state = calibState,
                    currentConfig = panelConfig.values,
                    sensors = CalibrationSensors.selectable(healthState.rows, calibState.reference),
                    frsiSensors = (CalibrationSensors.selectable(healthState.rows, calibState.frsiRoom) +
                        CalibrationSensors.selectable(healthState.rows, calibState.frsiWall)).distinct().sorted(),
                    onPickReference = { stopSaltWatch(SaltProgress.StopReason.USER); calibState = calibState.selectReference(it) },
                    onRead = { withConsolePermission { readCalibration() } },
                    onToggle = { key ->
                        calibState = calibState.copy(
                            selected = if (key in calibState.selected) calibState.selected - key else calibState.selected + key
                        )
                    },
                    onApply = { withConsolePermission { applyCalibration() } },
                    onPickSalt = { calibState = calibState.copy(magnesium = it) },
                    onSalt = { magnesium -> withConsolePermission { readSalt(magnesium) } },
                    onWatchSalt = { magnesium -> withConsolePermission { startSaltWatch(magnesium) } },
                    onStopWatch = { stopSaltWatch(SaltProgress.StopReason.USER) },
                    onApplyTwoPoint = { withConsolePermission { applyTwoPoint() } },
                    onBatteryMeasured = { calibState = calibState.copy(batteryMeasuredText = it.filter { c -> c.isDigit() }.take(4), batteryCal = null, message = null, isError = false) },
                    onBatteryRead = { withConsolePermission { readBatteryCal() } },
                    onApplyBattery = { withConsolePermission { applyBatteryCal() } },
                    onPickFrsiRoom = { calibState = calibState.copy(frsiRoom = it, frsi = null, message = null, isError = false) },
                    onPickFrsiWall = { calibState = calibState.copy(frsiWall = it, frsi = null, message = null, isError = false) },
                    onPickFrsiHours = { calibState = calibState.copy(frsiHours = it, frsi = null, message = null, isError = false) },
                    onFrsi = { withConsolePermission { readFrsi() } },
                    onApplyFrsi = { withConsolePermission { applyFrsi() } },
                    quickAvailable = SpreadCommand.quickAvailable(healthState.status?.powerSource),
                    onPickSpreadHours = { calibState = calibState.copy(spreadHours = it, spread = null, message = null, isError = false) },
                    onSpread = { withConsolePermission { readSpread() } },
                    onApplySpread = { proposal -> withConsolePermission { applySpread(proposal) } },
                    clock = calibChecks::nowMs,
                    onShareReport = { shareCalibrationReport() },
                    onCheck = { sensor -> if (!calibState.isBusy && !calibState.isWatching && !showCheckTooEarly(sensor)) withConsolePermission { runCheck(sensor) } },
                    onBack = { closeCalibration() }
                )
                BackHandler { closeCalibration() }
                return@setContent
            }
            if (showSetup) {
                SetupAssistantScreen(
                    state = setupState,
                    onScan = { toggleSetupScan() },
                    onUseScan = { useSetupScan() },
                    onChoose = { mac, name -> chooseSetupSensor(mac, name) },
                    onAssign = { withConsolePermission { setupAssign() } },
                    onCheck = { withConsolePermission { setupSend { setupAssistant.checkReception() } } },
                    onSalt = { withConsolePermission { setupSend { setupAssistant.beginCalibrate() } } },
                    onApply = { withConsolePermission { setupSend { setupAssistant.beginApply() } } },
                    onReadWeek = { withConsolePermission { setupSend { setupAssistant.beginReadWeek() } } },
                    onApplyOutdoor = { withConsolePermission { setupSend { setupAssistant.beginApplyOutdoor(panelConfig) } } },
                    onApplyDoor = { withConsolePermission { setupSend { setupAssistant.beginApplyDoor(panelConfig) } } },
                    onFinish = { setupAssistant.finish(); refreshSetup() },
                    onRestart = { restartSetup() },
                    onBack = { closeSetup() }
                )
                BackHandler { closeSetup() }
                return@setContent
            }
            if (showFinder) {
                SensorFinderScreen(
                    state = finderState,
                    panelConfig = panelConfig,
                    onScan = { startFinderScan() },
                    onStopScan = { stopFinderScan() },
                    onAssign = { slot, mac, name -> withConsolePermission { assignSensor(slot, mac, name) } },
                    onBack = { closeFinder() }
                )
                BackHandler { closeFinder() }
                return@setContent
            }
            if (showRejects) {
                RejectsScreen(
                    state = rejectsState,
                    panelConfig = panelConfig,
                    onRead = { withConsolePermission { readRejects() } },
                    onFix = { commands -> withConsolePermission { fixReject(commands) } },
                    onBack = { closeRejects() },
                    help = consoleClient.help,
                    onAdopt = { slot -> withConsolePermission { adoptNearest(slot) } }
                )
                BackHandler { closeRejects() }
                return@setContent
            }
            if (showConfigEditor) {
                ConfigEditorScreen(
                    state = configEditorState,
                    panelConfig = panelConfig,
                    status = healthState.status,
                    measuredConfig = healthState.measuredConfig,
                    profileStore = profileStore,
                    onRead = { withConsolePermission { applyConfigEditor(emptyList()) } },
                    onApply = { commands -> withConsolePermission { applyConfigEditor(commands) } },
                    onReadChanged = { withConsolePermission { readConfigChanged() } },
                    onBack = { closeConfigEditor() }
                )
                BackHandler { closeConfigEditor() }
                return@setContent
            }
            if (showAlertLimits) {
                AlertLimitScreen(
                    state = alertLimitState,
                    panelConfig = panelConfig,
                    onRead = { withConsolePermission { applyAlertLimits(emptyList()) } },
                    onApply = { commands -> withConsolePermission { applyAlertLimits(commands) } },
                    onBack = { closeAlertLimits() }
                )
                BackHandler { closeAlertLimits() }
                return@setContent
            }
            if (showSlots) {
                SlotConfigScreen(
                    state = slotState,
                    panelConfig = panelConfig,
                    formats = sourceBadges,
                    onApply = { commands -> withConsolePermission { applySlotCommands(commands) } },
                    onSwap = { command -> withConsolePermission { swapSlots(command) } },
                    onReplace = { command -> withConsolePermission { replaceSlot(command) } },
                    onBack = { closeSlots() }
                )
                BackHandler { closeSlots() }
                return@setContent
            }
            if (showChime) {
                ChimeScreen(
                    state = chimeState,
                    panelConfig = panelConfig,
                    onRead = { withConsolePermission { readChimeState() } },
                    onMute = { on -> withConsolePermission { setMute(on) } },
                    onTest = { bit -> withConsolePermission { testChime(bit) } },
                    onAckAll = { withConsolePermission { acknowledgeAll() } },
                    onSnooze = { minutes -> withConsolePermission { snoozeChime(minutes) } },
                    onBack = { closeChime() }
                )
                BackHandler { closeChime() }
                return@setContent
            }
            if (showHealth) {
                SensorHealthScreen(
                    state = healthState,
                    panelConfig = panelConfig,
                    onRead = { ensureConsolePermissionAndRead(CONSOLE_STATUS) },
                    configState = configState,
                    nowMillis = System.currentTimeMillis(),
                    onReadConfig = { ensureConsolePermissionAndRead(CONSOLE_CONFIG) },
                    onOpenCalibration = { showHealth = false; showCalib = true; withConsolePermission { readCalibAge() } },
                    onOpenBackup = { showHealth = false; showBackup = true },
                    onOpenFinder = { showHealth = false; showFinder = true },
                    onOpenChime = { showHealth = false; showChime = true },
                    onOpenSlots = { showHealth = false; showSlots = true },
                    onOpenAlertLimits = { showHealth = false; showAlertLimits = true },
                    onOpenConfigEditor = { showHealth = false; showConfigEditor = true },
                    onOpenRejects = { showHealth = false; showRejects = true },
                    clockState = clockState,
                    versionState = versionState,
                    onReadVersion = { ensureConsolePermissionAndRead(CONSOLE_VERSION) },
                    crashState = crashState,
                    onReadCrash = { ensureConsolePermissionAndRead(CONSOLE_CRASH) },
                    onAskClearCrash = { if (!crashState.isBusy) crashState = crashState.copy(confirmingClear = true) },
                    onConfirmClearCrash = { clearCrash() },
                    onCancelClearCrash = { crashState = crashState.copy(confirmingClear = false) },
                    onReadClock = { ensureConsolePermissionAndRead(CONSOLE_TIME) },
                    onSyncClock = { ensureConsolePermissionAndRead(CONSOLE_TIME_SET) },
                    rtcTrimState = rtcTrimState,
                    onTrimRtc = { ensureConsolePermissionAndRead(CONSOLE_RTC_TRIM) },
                    onShareReport = { shareDiagnosticsReport() },
                    selfTestState = selfTestState,
                    onRunSelfTest = { ensureConsolePermissionAndRead(CONSOLE_SELFTEST) },
                    receptionState = receptionState,
                    onReadReception = { ensureConsolePermissionAndRead(CONSOLE_RECEPTION) },
                    onApplyJumpAdvice = { applyJumpAdvice(it) },
                    onBack = { closeSensorHealth() }
                )
                BackHandler { closeSensorHealth() }
                return@setContent
            }
            // Determine effective outdoor climate
            val effectiveOutdoor: OutdoorClimate? = OutdoorResolver.resolve(
                source = outdoorSource,
                openMeteo = OutdoorResolver.cacheFor(openMeteoClimate, openMeteoLocation, outdoorLocation),
                tiles = snapshot?.frame?.tiles,
                frameReceivedAtMillis = snapshot?.receivedAtMillis,
                nowMillis = nowMillis
            )

            val currentRoomState = roomStates[focusedRoomIndex] ?: RoomVentilationState()
            val isVentilating = currentRoomState.isVentilating
            val durationMinutes = if (isVentilating && currentRoomState.startMillis != null) {
                (((nowMillis - currentRoomState.startMillis) / 60000L).coerceAtLeast(0L)).toInt()
            } else {
                0
            }

            val isSelfComparison = outdoorSource is OutdoorSource.SensorSlot &&
                (outdoorSource as OutdoorSource.SensorSlot).tileIndex == focusedRoomIndex

            val roomTile = snapshot?.frame?.tiles?.getOrNull(focusedRoomIndex)
            val roomFrameFresh = OutdoorResolver.isFrameFresh(snapshot?.receivedAtMillis, nowMillis)
            val advice = if (OutdoorResolver.mayAdvise(isSelfComparison, roomFrameFresh, roomTile, effectiveOutdoor)) {
                VentilationGuide.analysiereLueftung(
                    tempInnen = roomTile!!.temperatureC!!,
                    rFInnen = roomTile.humidityPct!!,
                    tempAussen = effectiveOutdoor!!.tempC,
                    rFAussen = effectiveOutdoor.rhPct,
                    istGeradeAmLueften = isVentilating,
                    lueftungsDauerMinuten = durationMinutes
                )
            } else {
                null
            }

            // Check for recommendation transitions and trigger vibrations/notifications
            LaunchedEffect(focusedRoomIndex, advice?.aktion, isVentilating) {
                val currentAdvice = advice
                val aktion = currentAdvice?.aktion
                val lastAktion = lastObservedAktionen[focusedRoomIndex]

                if (currentAdvice != null && aktion != null) {
                    if (lastAktion != null && lastAktion != aktion) {
                        when (aktion) {
                            VentilationAction.LUEFTUNG_STARTEN -> {
                                if (!isVentilating) {
                                    vibrateNotice()
                                }
                            }
                            VentilationAction.LUEFTUNG_BEENDEN,
                            VentilationAction.LUEFTUNG_ABBRECHEN -> {
                                if (isVentilating) {
                                    vibrateAlert()
                                    postVentilationNotification(
                                        title = currentAdvice.titel,
                                        message = currentAdvice.nachricht,
                                        notificationId = 1000 + focusedRoomIndex
                                    )
                                }
                            }
                            else -> {}
                        }
                    }
                    lastObservedAktionen[focusedRoomIndex] = aktion
                } else {
                    // A gap in the advice (stale frame, no weather) must not compare against an old action.
                    lastObservedAktionen.remove(focusedRoomIndex)
                }
            }

            val cellHistory by BleScanService.history.collectAsState()
            val cellKnownAtMillis = remember(cellHistory) { cellHistory.lastKnownCellMillis() }
            PhoneDashboardScreen(
                snapshot = snapshot,
                panelConfig = panelConfig,
                knownSlots = knownSlots,
                isScanning = isScanning,
                statusMessage = statusMessage,
                nowMillis = nowMillis,
                outdoorClimate = effectiveOutdoor,
                outdoorSource = outdoorSource,
                focusedRoomIndex = focusedRoomIndex,
                isVentilating = isVentilating,
                ventilationDurationMinutes = durationMinutes,
                ventilationAdvice = advice,
                isSelfComparison = isSelfComparison,
                showCell = CellVisibility.isVisible(
                    snapshot?.frame?.cellPercent,
                    cellKnownAtMillis,
                    nowMillis
                ),
                onToggleScan = {
                    if (isScanning) {
                        stopBleScan()
                    } else {
                        ensurePermissionAndStart()
                    }
                },
                onCycleOutdoorSource = {
                    cycleOutdoorSource()
                },
                onSelectRoomIndex = { index ->
                    focusedRoomIndex = index
                },
                onToggleVentilation = {
                    toggleVentilationForFocusedRoom()
                },
                onOpenSensorHealth = { showHealth = true },
                onOpenHistory = { showHistory = true },
                onOpenWeek = { showWeek = true },
                onOpenToday = { showToday = true },
                onOpenPanelPreview = { showPanelPreview = true },
                onOpenTail = { showTail = true },
                onOpenDays = { daysStored = DaysStore.load(this@MainActivity); showDays = true },
                onOpenEvents = { showEvents = true },
                recentEvents = recentEventState,
                alertCauses = alertCausesState,
                // A second tap while the permission dialog waits does nothing.
                onReadAlertCauses = {
                    if (pendingConsoleAction == null) {
                        alertCausesPending = true
                        withConsolePermission { readAlertCauses() }
                        alertCausesPending = false
                    }
                },
                // A second tap while the permission dialog waits does nothing.
                onReadRecentEvents = {
                    if (pendingConsoleAction == null) withConsolePermission { readRecentEvents() }
                },
                onOpenSetup = { restartSetup(); showSetup = true },
                sourceBadges = sourceBadges,
                outdoorLocation = outdoorLocation,
                showLocationDialog = showLocationDialog,
                onOpenLocation = { showLocationDialog = true },
                onDismissLocation = { showLocationDialog = false },
                onSaveLocation = { lat, lon, name -> saveOutdoorLocation(lat, lon, name) }
            )
        }
        handleCalibrationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // A denied scan permission shows a status hint. The scan button asks again on demand.
        if (!scanPermissionDenied && !BleScanService.isScanning.value) {
            ensurePermissionAndStart()
        }
    }

    override fun onStop() {
        val consoleWasRunning = consoleClient.isRunning
        stopSaltWatch(SaltProgress.StopReason.LINK_LOST)
        consoleClient.cancel()
        consoleClient.endSession()
        stopFinderScan(stopFromScreen = true)
        if (showSetup) onSetupStop(consoleWasRunning)
        if (finderState.isBusy) {
            finderState = finderState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, CONFIG lesen")
        }
        healthState = healthState.copy(isReading = false)
        configState = configState.copy(isReading = false)
        if (weekState.isReading) weekState = WeekState(message = "Abgebrochen. Erneut lesen.")
        if (todayState.isReading) todayState = TodayState(message = "Abgebrochen. Erneut lesen.", sensor = todayState.sensor)
        if (tailState.isReading) tailState = TailState(message = "Abgebrochen. Erneut lesen.")
        if (daysState.isReading) daysState = DaysState(message = "Abgebrochen. Erneut lesen.")
        if (panelHistory.isReading) panelHistory = PanelHistoryState(message = "Abgebrochen. Erneut lesen.")
        if (eventState.isReading) eventState = EventLogState(message = "Abgebrochen. Erneut lesen.")
        if (recentEventState.isReading) recentEventState = EventLogState(message = "Abgebrochen. Erneut lesen.")
        if (alertCausesState.isReading) alertCausesState = AlertCausesState(message = "Abgebrochen. Erneut tippen.")
        if (rejectsState.isBusy) {
            rejectsState = RejectsState(
                message = if (rejectsState.isFixing) "Abgebrochen. Zustand des Panels unbekannt, erneut lesen." else "Abgebrochen. Erneut lesen."
            )
        }
        if (versionState.isBusy) versionState = VersionState(message = "Abgebrochen. Erneut lesen.")
        if (crashState.isBusy) crashState = CrashState(message = "Abgebrochen. Zustand der Absturzdaten unbekannt, erneut lesen.")
        if (selfTestState.isBusy) selfTestState = SelfTestRunState(message = "Abgebrochen. Erneut starten.")
        if (receptionState.isBusy) receptionState = ReceptionStripState(message = "Abgebrochen. Erneut lesen.")
        if (clockState.isBusy) clockState = ClockState(message = "Abgebrochen. Zustand der Panel-Uhr unbekannt, Read clock tippen")
        if (chimeState.isBusy) chimeState = chimeState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, STATUS lesen")
        if (alertLimitState.isBusy) {
            alertLimitState = alertLimitState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, CONFIG lesen")
        }
        if (configEditorState.isBusy) {
            configEditorState = configEditorState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, CONFIG lesen")
        }
        if (backupState.isBusy) {
            backupState = backupState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, CONFIG lesen")
        }
        if (calibState.isBusy) {
            calibState = calibState.copy(isBusy = false, isError = consoleWasRunning, message = if (!consoleWasRunning) null else "Abgebrochen. Zustand des Panels unbekannt, CONFIG lesen")
        }
        // Background scanning continues in BleScanService.
        lastObservedAktionen.clear()
        super.onStop()
    }

    private val backupFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadBackupFile(uri)
    }

    private val consolePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val action = pendingConsoleAction
        if (action != null) {
            pendingConsoleAction = null
            if (grants.isNotEmpty() && grants.values.all { it }) action()
            else if (showEvents) eventState = EventLogState(message = "Bluetooth-Berechtigung fehlt")
            else if (alertCausesState.isReading) alertCausesState = AlertCausesState(message = "Bluetooth-Berechtigung fehlt")
            else if (!hasOpenConsoleScreen()) recentEventState = EventLogState(message = "Bluetooth-Berechtigung fehlt")
            else if (showRejects) rejectsState = RejectsState(message = "Bluetooth-Berechtigung fehlt")
            else if (showHistory) panelHistory = PanelHistoryState(message = "Bluetooth-Berechtigung fehlt")
            else if (showWeek) weekState = WeekState(message = "Bluetooth-Berechtigung fehlt")
            else if (showToday) todayState = TodayState(message = "Bluetooth-Berechtigung fehlt", sensor = todayState.sensor)
            else if (showTail) tailState = TailState(message = "Bluetooth-Berechtigung fehlt")
            else if (showDays) daysState = DaysState(message = "Bluetooth-Berechtigung fehlt")
            else if (showSetup) setupState = setupState.copy(isBusy = false, message = "Bluetooth-Berechtigung fehlt")
            else if (showFinder) finderState = finderState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else if (showAlertLimits) alertLimitState = alertLimitState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else if (showConfigEditor) configEditorState = configEditorState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else if (showSlots) slotState = slotState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else if (showChime) chimeState = chimeState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else if (showBackup) backupState = backupState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            else calibState = calibState.copy(isBusy = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
            return@registerForActivityResult
        }
        if (!showHealth) return@registerForActivityResult
        val command = pendingConsoleCommand
        if (grants.values.all { it }) {
            runConsoleCommand(command)
        } else if (command == CONSOLE_VERSION) {
            versionState = VersionState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_CRASH) {
            crashState = CrashState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_RECEPTION) {
            receptionState = ReceptionStripState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_SELFTEST) {
            selfTestState = SelfTestRunState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_RTC_TRIM) {
            rtcTrimState = RtcTrimState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_TIME || command == CONSOLE_TIME_SET) {
            clockState = ClockState(message = "Bluetooth-Berechtigung fehlt")
        } else if (command == CONSOLE_CONFIG) {
            configState = configState.copy(isReading = false, message = "Bluetooth-Berechtigung fehlt")
        } else {
            healthState = SensorHealthState(message = "Bluetooth-Berechtigung fehlt")
        }
    }

    /** Sends the rows of one range as CSV text. The cap keeps the intent below the binder limit. */
    private fun shareHistoryCsv(history: TelemetryHistory, range: HistoryRange) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, history.forRange(range, System.currentTimeMillis()).toCsv(HistoryScreenText.SHARE_MAX_ROWS))
        }
        startActivity(Intent.createChooser(send, "Share CSV"))
    }

    /** Sends the diagnostics report as text. Names and MACs stay hidden; the report holds no Wi-Fi data. */
    private fun shareDiagnosticsReport() {
        val text = DiagnosticsReport.build(versionState.reply, healthState.status, lastRejects, crash = crashState.outcome, showMissingCrash = true, selfTest = selfTestState.reply, reception = receptionState.rows.takeIf { receptionState.hasReply }, calibrationAge = calibState.age)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Bericht teilen"))
    }

    /** Shares the Markdown calibration report of the replies read so far; a part that was not read shows `--`. */
    private fun shareCalibrationReport() {
        val text = CalibrationReport.render(
            generatedMs = System.currentTimeMillis(),
            version = CalibrationReport.Part(versionState.reply, calibReadLog.time(CalibrationReadLog.Part.VERSION)),
            changed = CalibrationReport.Part(configEditorState.changed, calibReadLog.time(CalibrationReadLog.Part.CONFIG_CHANGED)),
            spread = CalibrationReport.Part(calibState.spread, calibReadLog.time(CalibrationReadLog.Part.SPREAD)),
            age = CalibrationReport.Part(calibState.age, calibReadLog.time(CalibrationReadLog.Part.CALIB_AGE)),
            salt = CalibrationReport.Part(calibState.naCl, calibReadLog.time(CalibrationReadLog.Part.SALT)),
            saltMagnesium = CalibrationReport.Part(calibState.mgCl2, calibReadLog.time(CalibrationReadLog.Part.SALT_MAGNESIUM))
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Calibration report")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Bericht teilen"))
    }

    /** Sends the event rows as CSV text, oldest first. */
    private fun shareEventsCsv(rows: List<EventRow>) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, EventCsv.format(rows))
        }
        startActivity(Intent.createChooser(send, "Share CSV"))
    }

    /** Sends the seven-day rows as CSV text. */
    private fun shareWeekCsv(rows: List<WeekRow>) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_TEXT, WeekCsv.format(rows, panelConfig))
        }
        startActivity(Intent.createChooser(send, "Share CSV"))
    }

    private fun closeEvents() {
        consoleClient.cancel()
        pendingConsoleAction = null
        eventState = EventLogState()
        // The cancel drops the callback of a running card read, so the card must not stay on "Lese…".
        if (recentEventState.isReading) recentEventState = EventLogState(message = "Abgebrochen. Erneut lesen.")
        if (alertCausesState.isReading) alertCausesState = AlertCausesState(message = "Abgebrochen. Erneut tippen.")
        showEvents = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `EVENTS` after a tap. A failed CRC-32 or a timeout gives one error text; the command is not repeated. */
    private fun readEvents() {
        stopBleScan()
        eventState = EventLogState(isReading = true)
        consoleClient.send("EVENTS") { reply -> eventState = eventLogStateOf(reply) }
    }

    /** Turns one console reply to `EVENTS` or `EVENTS <N>` into the state of a screen or a card. */
    private fun eventLogStateOf(reply: ConsoleReply): EventLogState = when (reply) {
        is ConsoleReply.Frame -> try {
            val log = EventsReply.parse(reply.lines)
            EventLogState(rows = log.rows, dropped = log.dropped, loaded = true)
        } catch (e: ParseException) {
            EventLogState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
        }
        else -> EventLogState(message = BleConsoleClient.errorText(reply))
    }

    /** True while a full-screen console screen replaces the dashboard. */
    private fun hasOpenConsoleScreen(): Boolean =
        showEvents || showRejects || showHistory || showWeek || showToday || showTail || showDays || showSetup || showFinder ||
            showAlertLimits || showConfigEditor || showSlots || showChime || showBackup || showCalib || showHealth

    /** Sends `EVENTS 3` after a tap on the dashboard card. The scan restarts after the reply when it ran before. */
    private fun readRecentEvents() {
        val wasScanning = BleScanService.isScanning.value
        stopBleScan()
        recentEventState = EventLogState(isReading = true)
        consoleClient.send(EventsReply.newestCommand(RECENT_EVENT_COUNT)) { reply ->
            recentEventState = eventLogStateOf(reply)
            if (wasScanning && !hasOpenConsoleScreen() && !scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
        }
    }

    /** Sends `ALERTS` after a tap on the alarm card. The scan restarts after the reply when it ran before. */
    private fun readAlertCauses() {
        val wasScanning = BleScanService.isScanning.value
        stopBleScan()
        alertCausesState = AlertCausesState(isReading = true)
        consoleClient.send("ALERTS") { reply ->
            alertCausesState = AlertCausesState.of(reply, panelConfig.tileNames, corruptText = BleConsoleClient.errorText(reply))
            if (wasScanning && !hasOpenConsoleScreen() && !scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
        }
    }

    private fun closePanelHistory() {
        consoleClient.cancel()
        pendingConsoleAction = null
        panelHistory = PanelHistoryState()
        showPanelHistory = false
        showHistory = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `HISTORY <N>` for one [sensor], `HISTORY` for `null`, after a tap. A failed read keeps the local curves. */
    private fun readPanelHistory(sensor: Int?) {
        stopBleScan()
        panelHistory = PanelHistoryState(isReading = true)
        showPanelHistory = false
        consoleClient.send(HistoryCommand.line(sensor)) { reply ->
            // An older firmware answers `HISTORY <N>` with `ERR`. Send `HISTORY` once and keep the rows of the sensor.
            if (reply is ConsoleReply.Status && HistoryCommand.shouldFallBack(sensor, reply.line)) {
                consoleClient.send(HistoryCommand.line(null)) { full -> finishPanelHistory(full, sensor) }
            } else {
                finishPanelHistory(reply, sensor)
            }
        }
    }

    private fun finishPanelHistory(reply: ConsoleReply, sensor: Int?) {
        val readAt = System.currentTimeMillis()
        when (reply) {
            is ConsoleReply.Frame -> try {
                val parsed = HistoryReply.parse(reply.lines)
                val rows = if (sensor == null) parsed else HistoryCommand.filter(parsed, sensor)
                if (sensor != null && PanelHistoryChart.sensors(rows).isEmpty()) {
                    panelHistory = PanelHistoryState(message = "Keine Werte für diesen Raum")
                } else {
                    panelHistory = PanelHistoryState(rows = rows, readAtMillis = readAt, loaded = true)
                    showPanelHistory = true
                }
            } catch (e: ParseException) {
                panelHistory = PanelHistoryState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
            }
            else -> panelHistory = PanelHistoryState(message = BleConsoleClient.errorText(reply))
        }
    }

    private fun closeWeek() {
        consoleClient.cancel()
        pendingConsoleAction = null
        weekState = WeekState()
        showWeek = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `WEEK` after a tap. */
    private fun readWeek() {
        stopBleScan()
        weekState = WeekState(isReading = true)
        consoleClient.send("WEEK") { reply ->
            weekState = when (reply) {
                is ConsoleReply.Frame -> try {
                    WeekState(rows = WeekReply.parse(reply.lines))
                } catch (e: ParseException) {
                    WeekState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> WeekState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    private fun closeToday() {
        consoleClient.cancel()
        pendingConsoleAction = null
        todayState = TodayState()
        showToday = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `TODAY <N>` for one room, or `TODAY` for all rooms, after a tap. An old firmware answers `ERR BAD_ARG`; then `TODAY` follows once. */
    private fun readToday() {
        stopBleScan()
        val sensor = todayState.sensor
        todayState = TodayState(isReading = true, sensor = sensor)
        consoleClient.send(TodayCommand.line(sensor)) { first ->
            val status = (first as? ConsoleReply.Status)?.line
            if (status != null && TodayCommand.needsFallback(sensor, status)) {
                consoleClient.send(TodayCommand.ALL) { full -> todayState = todayResult(full, sensor) }
            } else {
                todayState = todayResult(first, sensor)
            }
        }
    }

    private fun todayResult(reply: ConsoleReply, sensor: Int?): TodayState = when (reply) {
        is ConsoleReply.Frame -> try {
            TodayState(rows = TodayCommand.select(TodayReply.parse(reply.lines), sensor), hasRead = true, sensor = sensor)
        } catch (e: ParseException) {
            TodayState(message = "Antwort nicht lesbar: ${e.line.take(80)}", sensor = sensor)
        }
        is ConsoleReply.Status ->
            TodayState(message = TodayReply.statusText(reply.line) ?: BleConsoleClient.errorText(reply), sensor = sensor)
        else -> TodayState(message = BleConsoleClient.errorText(reply), sensor = sensor)
    }

    private fun closeTail() {
        consoleClient.cancel()
        pendingConsoleAction = null
        tailState = TailState()
        showTail = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `TAIL <N>` after a tap. */
    private fun readTail() {
        val command = TailCommand.text(tailRows)
        if (command == null) {
            tailState = TailState(message = "Ungültige Zeilenzahl")
            return
        }
        stopBleScan()
        tailState = TailState(isReading = true)
        consoleClient.send(command) { reply ->
            tailState = when (reply) {
                is ConsoleReply.Frame -> try {
                    TailState(rows = TailReply.parse(reply.lines))
                } catch (e: ParseException) {
                    TailState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> TailState(message = TailCommand.errorText(reply.line) ?: BleConsoleClient.errorText(reply))
                else -> TailState(message = BleConsoleClient.errorText(reply))
            }
            runCatching { saveWidgetForecast(tailState.rows) }
        }
    }

    /** Keeps the earliest battery change of a tail read for the home screen widget and redraws it. */
    private fun saveWidgetForecast(rows: List<TailRow>) {
        // A read below 7 days cannot give a forecast, so it keeps the stored value (`TAIL` gives at most 72 rows).
        if (rows.isEmpty() || BatteryForecast.needsLongerLog(rows)) return
        val next = BatteryForecast.earliest(rows, BatteryForecast.limitPct(panelConfig))
        val context = applicationContext
        WidgetSnapshotStore.saveForecast(context, next?.let { WidgetSnapshotStore.Forecast(it.first, it.second) })
        lifecycleScope.launch { ClimateWidget().updateAll(context) }
    }

    /** Keeps the oldest due sensor of a `CALIB AGE` read for the home screen widget and redraws it. */
    private fun saveWidgetCalibrationDue(rows: List<com.rlcdpanel.phone.protocol.CalibrationAgeRow>) {
        val context = applicationContext
        val due = ClimateWidgetModel.oldestCalibrationDue(rows, panelConfig.calibMaxAgeDays, System.currentTimeMillis())
        WidgetSnapshotStore.saveCalibrationDue(context, due)
        lifecycleScope.launch { ClimateWidget().updateAll(context) }
    }

    private fun closeDays() {
        consoleClient.cancel()
        pendingConsoleAction = null
        daysState = DaysState()
        showDays = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends `DAYS <N>` after a tap. */
    private fun readDays() {
        val command = DaysReply.command(daysRows)
        if (command == null) {
            daysState = DaysState(message = "Ungültige Tageszahl")
            return
        }
        stopBleScan()
        daysState = DaysState(isReading = true)
        consoleClient.send(command) { reply ->
            daysState = when (reply) {
                is ConsoleReply.Frame -> try {
                    DaysReply.parse(reply.lines).let { rows ->
                        daysStored = DaysStore.add(this@MainActivity, rows)
                        DaysState(rows = rows)
                    }
                } catch (e: ParseException) {
                    DaysState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> DaysState(message = DaysReply.errorText(reply.line) ?: BleConsoleClient.errorText(reply))
                else -> DaysState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    private fun shareDaysCsv(rows: List<DaysRow>) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_TEXT, DaysReply.csv(rows, panelConfig))
        }
        startActivity(Intent.createChooser(send, "Share CSV"))
    }

    private fun closeFinder() {
        stopFinderScan()
        consoleClient.cancel()
        pendingConsoleAction = null
        finderList.clear()
        finderState = SensorFinderState()
        showFinder = false
        showHealth = true
    }

    private fun hasFinderScanPermission(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_SCAN
        else Manifest.permission.ACCESS_FINE_LOCATION
        return ContextCompat.checkSelfPermission(this, needed) == PackageManager.PERMISSION_GRANTED
    }

    /** Publishes the series statistics and the stop reason to the finder screen. */
    private fun publishFinderSeries() {
        finderState = finderState.copy(
            series = finderSeries.stats().associateBy { it.mac },
            seriesStop = finderSeries.stopReason
        )
    }

    /** Stops the series with [reason] and keeps its values on the screen. */
    private fun stopFinderSeries(reason: SignalSeries.StopReason) {
        finderTicker?.cancel()
        finderTicker = null
        finderSeries.stop(reason)
        if (showFinder) publishFinderSeries()
    }

    /** Closes elapsed windows each second and stops the series when the scan permission is lost. */
    private fun startFinderTicker() {
        finderTicker?.cancel()
        finderTicker = lifecycleScope.launch {
            while (finderSeries.isRunning) {
                delay(1000)
                if (!hasFinderScanPermission()) {
                    finderScanner?.stop()
                    finderState = finderState.copy(isScanning = false, isError = true, message = "Bluetooth-Berechtigung fehlt")
                    stopFinderSeries(SignalSeries.StopReason.PERMISSION_LOST)
                    return@launch
                }
                finderSeries.advance()
                publishFinderSeries()
            }
        }
    }

    /** Starts the finder scan after a tap; the background scan of the telemetry pauses meanwhile. */
    private fun startFinderScan() {
        if (!hasFinderScanPermission()) {
            finderState = finderState.copy(isError = true, message = "Bluetooth-Berechtigung fehlt. Erst Sensor-Status öffnen und erlauben.")
            return
        }
        stopBleScan()
        finderList.clear()
        finderSeries.start()
        val scanner = finderScanner ?: SensorFinderScanner(
            this,
            onResult = { ad, rssi ->
                // A result that arrives after stop or close must not refill the list.
                if (showFinder && finderState.isScanning) {
                    finderList.add(ad, rssi, System.currentTimeMillis())
                    finderSeries.record(ad.mac, rssi)
                    finderState = finderState.copy(rows = finderList.sorted())
                }
            },
            onError = { text ->
                finderState = finderState.copy(isScanning = false, isError = true, message = text)
                stopFinderSeries(
                    if (!hasFinderScanPermission()) SignalSeries.StopReason.PERMISSION_LOST
                    else SignalSeries.StopReason.SCAN_FAILED
                )
            }
        ).also { finderScanner = it }
        val started = scanner.start()
        finderState = SensorFinderState(isScanning = started, message = if (started) null else finderState.message, isError = !started)
        if (started) startFinderTicker() else stopFinderSeries(SignalSeries.StopReason.SCAN_FAILED)
    }

    /** Stops the finder scan. Called from the button, `closeFinder` and `onStop`. */
    private fun stopFinderScan(stopFromScreen: Boolean = false) {
        finderScanner?.stop()
        stopFinderSeries(if (stopFromScreen) SignalSeries.StopReason.SCREEN_STOPPED else SignalSeries.StopReason.USER)
        if (finderState.isScanning) finderState = finderState.copy(isScanning = false)
    }

    /** Sends `SET slotN_mac`, `SET slotN_name` and `CONFIG` after a tap. The first `ERR` stops the batch. */
    private fun assignSensor(slot: Int, mac: String, name: String) {
        val commands = SlotAssignment.batch(slot, mac, name)
        if (commands == null || SlotAssignment.warning(slot, mac, panelConfig) != null) {
            finderState = finderState.copy(isBusy = false, isError = true, message = "Eingabe ungültig oder MAC doppelt")
            return
        }
        stopFinderScan()
        stopBleScan()
        finderState = finderState.copy(isBusy = true, isError = false, message = null)
        SlotAssignment.run(commands, consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    }
                }
            }
            finderState = finderState.copy(isBusy = false, isError = !result.ok, message = result.summary)
        }
    }

    // MARK: Setup assistant

    private fun refreshSetup(message: String? = setupState.message, busy: Boolean = false) {
        val a = setupAssistant
        setupState = SetupState(
            step = a.step,
            stopText = a.stop?.text,
            notice = a.notice,
            candidates = a.candidates(panelConfig),
            chosenMac = a.chosenMac,
            slot = a.slot,
            verifyTries = a.verifyTries,
            proposalText = a.proposal?.let { "${it.key} = ${it.value}" },
            outdoorText = a.outdoorProposal(panelConfig)?.text,
            doorText = a.doorProposal(panelConfig)?.text,
            isScanning = setupState.isScanning,
            isBusy = busy,
            message = message
        )
    }

    private fun restartSetup() {
        setupSession++
        stopFinderScan()
        consoleClient.cancel()
        pendingConsoleAction = null
        setupAssistant.restart()
        finderList.clear()
        setupState = SetupState()
    }

    private fun closeSetup() {
        restartSetup()
        showSetup = false
    }

    /** `onStop` ends a running console command and drops each callback of the old session. The assistant stops. */
    private fun onSetupStop(consoleWasRunning: Boolean) {
        setupSession++
        setupState = setupState.copy(isScanning = false, isBusy = false)
        if (consoleWasRunning || setupAssistant.pending != null) {
            setupAssistant.linkLost("App im Hintergrund")
        }
        refreshSetup()
    }

    private fun toggleSetupScan() {
        if (setupState.isScanning) {
            finderScanner?.stop()
            setupState = setupState.copy(isScanning = false)
            return
        }
        showFinderForScan()
    }

    /** Starts the phone scan for the assistant. The rows land in [finderList]; the user takes them with a tap. */
    private fun showFinderForScan() {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            setupState = setupState.copy(message = "Bluetooth-Berechtigung fehlt. Erst Sensor-Status öffnen und erlauben.")
            return
        }
        stopBleScan()
        finderList.clear()
        val scanner = finderScanner ?: SensorFinderScanner(
            this,
            onResult = { ad, rssi ->
                if (showFinder && finderState.isScanning) {
                    finderList.add(ad, rssi, System.currentTimeMillis())
                    finderState = finderState.copy(rows = finderList.sorted())
                } else if (showSetup && setupState.isScanning) {
                    finderList.add(ad, rssi, System.currentTimeMillis())
                }
            },
            onError = { text ->
                finderState = finderState.copy(isScanning = false, isError = true, message = text)
                setupState = setupState.copy(isScanning = false, message = text)
            }
        ).also { finderScanner = it }
        val started = scanner.start()
        setupState = setupState.copy(isScanning = started, message = if (started) "Suche läuft…" else setupState.message)
    }

    private fun useSetupScan() {
        finderScanner?.stop()
        setupState = setupState.copy(isScanning = false)
        setupAssistant.scanned(finderList.sorted(), panelConfig)
        refreshSetup(message = null)
    }

    private fun chooseSetupSensor(mac: String, name: String) {
        setupAssistant.choose(mac, name, panelConfig)
        refreshSetup(message = null)
    }

    /** Sends [command] for the current session. A busy console ends the assistant with a stop text. */
    private fun setupConsole(command: String, session: Int, onReply: (ConsoleReply) -> Unit) {
        if (consoleClient.isRunning) {
            setupAssistant.commandNotSent()
            refreshSetup()
            return
        }
        consoleClient.send(command) { reply -> if (session == setupSession) onReply(reply) }
    }

    /** One tap: read `STATUS` and `CONFIG` (read only), then the assistant gives the first `SET`. */
    private fun setupAssign() {
        stopBleScan()
        stopFinderScan()
        val session = setupSession
        refreshSetup(message = null, busy = true)
        setupConsole(CONSOLE_STATUS, session) { statusReply ->
            val status = (statusReply as? ConsoleReply.Frame)?.let {
                try { StatusReply.parse(it.lines) } catch (_: ParseException) { null }
            }
            if (status == null) {
                setupAssistant.failure(statusReply)
                refreshSetup()
                return@setupConsole
            }
            setupConsole(CONSOLE_CONFIG, session) { configReply ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, configReply, System.currentTimeMillis()) }
                    if (session != setupSession) return@launch
                    if (info == null) {
                        setupAssistant.failure(configReply)
                        refreshSetup()
                        return@launch
                    }
                    val loaded = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                    if (session != setupSession) return@launch
                    panelConfig = loaded
                    configState = ConfigReadState(info = info)
                    setupSend { setupAssistant.beginAssign(status, panelConfig) }
                }
            }
        }
    }

    /** Sends the command that [next] gives, then each following command of the same tap. */
    private fun setupSend(next: () -> String?) {
        stopBleScan()
        stopFinderScan()
        val session = setupSession
        val command = next()
        if (command == null) { refreshSetup(); return }
        refreshSetup(message = null, busy = true)
        setupConsole(command, session) { reply ->
            setupAssistant.receive(reply)
            if (command == CONSOLE_CONFIG && reply is ConsoleReply.Frame) {
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, reply, System.currentTimeMillis()) }
                    if (session != setupSession) return@launch
                    if (info != null) {
                        val loaded = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        if (session != setupSession) return@launch
                        panelConfig = loaded
                        configState = ConfigReadState(info = info)
                    }
                    setupSend { setupAssistant.nextCommand() }
                }
            } else {
                setupSend { setupAssistant.nextCommand() }
            }
        }
    }

    private fun closeRejects() {
        consoleClient.cancel()
        pendingConsoleAction = null
        rejectsState = RejectsState()
        showRejects = false
        showHealth = true
    }

    /** Sends `REJECTS` after a tap. A failed CRC-32 or a timeout gives one error text; the command is not repeated. */
    private fun readRejects(info: String? = null, error: String? = null) {
        stopBleScan()
        lastRejects = null
        rejectsState = RejectsState(isReading = true, info = info, message = error)
        consoleClient.send("REJECTS") { reply ->
            rejectsState = when (reply) {
                is ConsoleReply.Frame -> try {
                    val log = RejectsReply.parse(reply.lines)
                    lastRejects = log
                    RejectsState(rows = log.rows, dropped = log.dropped, loaded = true, info = info, message = error)
                } catch (e: ParseException) {
                    RejectsState(message = joinTexts(error, "Antwort nicht lesbar: ${e.line.take(80)}"), info = info)
                }
                else -> RejectsState(message = joinTexts(error, BleConsoleClient.errorText(reply)), info = info)
            }
        }
    }

    private fun joinTexts(first: String?, second: String): String = if (first == null) second else "$first. $second"

    /** Sends the slot [commands] (`SET slotN_mac=` or `SLOT CLEAR <N>`), then `CONFIG` and `REJECTS` again. */
    private fun fixReject(commands: List<String>) {
        stopBleScan()
        rejectsState = rejectsState.copy(isFixing = true, message = null, info = null)
        SlotAssignment.run(commands, consoleClient::send) { result ->
            fun reread() {
                // A reply that arrives after closeRejects must not open the list again.
                if (!showRejects) return
                if (result.ok) readRejects(info = result.summary)
                else readRejects(error = result.summary)
            }
            val frame = result.config
            if (frame == null) {
                reread()
            } else {
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    }
                    reread()
                }
            }
        }
    }

    /**
     * Sends `SLOT ADOPT <N>`, then `STATUS` and `CONFIG` (the fixed MAC and the offsets changed), then `REJECTS` again.
     * Only the confirmation dialog of the rejects screen calls it, and only when `HELP` lists the command.
     * An `ERR` reply sends no follow-up; a timeout or a corrupt reply still sends them, because the command can have run. No command is retried.
     */
    private fun adoptNearest(slot: Int) {
        val line = SlotAdoptCommand.line(slot) ?: return
        if (!writeAllowed(line) || !SlotAdoptCommand.isListed(consoleClient.help)) return
        stopBleScan()
        rejectsState = rejectsState.copy(isFixing = true, message = null, info = null)
        consoleClient.send(line) { reply ->
            val (text, isError) = SlotAdoptCommand.result(slot, reply)
            val failure = if (reply is ConsoleReply.Corrupt) BleConsoleClient.errorText(reply) else text
            // A reply that arrives after closeRejects must not open the list again.
            if (!showRejects) return@send
            if (isError && reply is ConsoleReply.Status) {
                readRejects(error = text)
                return@send
            }
            consoleClient.send(CONSOLE_STATUS) { status ->
                consoleClient.send(CONSOLE_CONFIG) { config ->
                    if (!showRejects) return@send
                    if (!isError) applyStatusReply(status)
                    lifecycleScope.launch {
                        if (config is ConsoleReply.Frame) {
                            val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, config, System.currentTimeMillis()) }
                            if (info != null) {
                                panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                                configState = ConfigReadState(info = info)
                            }
                        }
                        if (!showRejects) return@launch
                        if (isError) readRejects(error = "$failure, Stand unbestätigt") else readRejects(info = text)
                    }
                }
            }
        }
    }

    private fun closeSlots() {
        consoleClient.cancel()
        pendingConsoleAction = null
        slotState = SlotConfigState()
        showSlots = false
        showHealth = true
    }

    /** Sends the slot [commands] one by one, then `CONFIG`. The first `ERR` stops the batch. */
    private fun applySlotCommands(commands: List<String>) {
        stopBleScan()
        slotState = slotState.copy(isBusy = true, isError = false, readOnly = false, message = null)
        SlotAssignment.run(commands, consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    } else if (showSlots) {
                        slotState = slotState.copy(isError = true, message = "Panel liefert keine SD-Einstellungen. Anzeige ist alt, CONFIG lesen")
                    }
                }
            }
            // A reply that arrives after closeSlots must not mark the reset screen as busy or failed.
            if (showSlots) {
                slotState = slotState.copy(isBusy = false, isError = !result.ok, readOnly = result.readOnly, message = result.summary)
            }
        }
    }

    /** Sends one `SLOT SWAP <A> <B>`, then `STATUS` after an `OK` reply. */
    private fun swapSlots(command: String) {
        stopBleScan()
        slotState = slotState.copy(isBusy = true, isError = false, readOnly = false, message = null)
        consoleClient.send(command) { reply ->
            val line = (reply as? ConsoleReply.Status)?.line
            if (line != null && SlotConfig.swapSucceeded(line)) {
                consoleClient.send(CONSOLE_STATUS) { status ->
                    // A reply after closeSlots must not overwrite the state of another screen.
                    if (showSlots) {
                        applyStatusReply(status)
                        val note = if (status is ConsoleReply.Frame) "" else ". STATUS lesen fehlgeschlagen"
                        slotState = slotState.copy(isBusy = false, isError = false, message = SlotConfig.swapResultText(line) + note)
                    }
                }
            } else if (showSlots) {
                val text = line?.let { SlotConfig.swapResultText(it) } ?: SlotAssignment.failureText(reply)
                slotState = slotState.copy(isBusy = false, isError = true, readOnly = line?.startsWith("ERR READ_ONLY") == true, message = text)
            }
        }
    }

    /** Sends one `SLOT REPLACE <N> <MAC>`, then `STATUS` and `CONFIG` after an `OK` reply (the fixed MAC and the offsets changed). */
    private fun replaceSlot(command: String) {
        stopBleScan()
        slotState = slotState.copy(isBusy = true, isError = false, readOnly = false, message = null)
        consoleClient.send(command) { reply ->
            val line = (reply as? ConsoleReply.Status)?.line
            if (line != null && SlotConfig.replaceSucceeded(line)) {
                consoleClient.send(CONSOLE_STATUS) { status ->
                    consoleClient.send(CONSOLE_CONFIG) { config ->
                        // A reply after closeSlots must not overwrite the state of another screen.
                        if (showSlots) {
                            applyStatusReply(status)
                            val notes = (if (status is ConsoleReply.Frame) "" else ". STATUS lesen fehlgeschlagen") +
                                (if (config is ConsoleReply.Frame) "" else ". CONFIG lesen fehlgeschlagen")
                            slotState = slotState.copy(isBusy = false, isError = false, message = SlotConfig.replaceResultText(line) + notes)
                        }
                        if (config is ConsoleReply.Frame) {
                            lifecycleScope.launch {
                                val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, config, System.currentTimeMillis()) }
                                if (info != null) {
                                    panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                                    configState = ConfigReadState(info = info)
                                }
                            }
                        }
                    }
                }
            } else if (showSlots) {
                val text = line?.let { SlotConfig.replaceResultText(it) } ?: SlotAssignment.failureText(reply)
                slotState = slotState.copy(isBusy = false, isError = true, readOnly = line?.startsWith("ERR READ_ONLY") == true, message = text)
            }
        }
    }

    private fun closeAlertLimits() {
        consoleClient.cancel()
        pendingConsoleAction = null
        alertLimitState = AlertLimitState()
        showAlertLimits = false
        showHealth = true
    }

    /** Sends the alert limit [commands] one by one, then `CONFIG`; no command only reads `CONFIG`. The first `ERR` stops the batch. */
    private fun applyAlertLimits(commands: List<String>) {
        stopBleScan()
        alertLimitState = alertLimitState.copy(isBusy = true, isError = false, message = null)
        AlertLimits.run(commands, consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    } else if (showAlertLimits) {
                        alertLimitState = alertLimitState.copy(isError = true, message = "Panel liefert keine SD-Einstellungen. Anzeige ist alt, CONFIG lesen")
                    }
                }
            }
            // A reply that arrives after closeAlertLimits must not mark the reset screen as busy or failed.
            if (showAlertLimits) {
                alertLimitState = alertLimitState.copy(isBusy = false, isError = !result.ok, message = result.summary)
            }
        }
    }

    private fun closeConfigEditor() {
        consoleClient.cancel()
        pendingConsoleAction = null
        configEditorState = ConfigEditorState()
        showConfigEditor = false
        showHealth = true
    }

    /** Sends the config [commands] one by one, then `CONFIG`; no command only reads `CONFIG`. The first `ERR` drops the remaining `SET`. */
    private fun applyConfigEditor(commands: List<String>) {
        stopBleScan()
        configEditorState = configEditorState.copy(isBusy = true, isError = false, message = null)
        ConfigSchema.run(commands, consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    } else if (showConfigEditor) {
                        configEditorState = configEditorState.copy(isError = true, message = "Panel liefert keine SD-Einstellungen. Anzeige ist alt, CONFIG lesen")
                    }
                }
            }
            // A reply that arrives after closeConfigEditor must not mark another screen as busy or failed.
            if (showConfigEditor) {
                configEditorState = configEditorState.copy(isBusy = false, isError = !result.ok, readOnly = result.readOnly, message = result.summary)
                // Show the changed keys again after a batch (also a pure CONFIG read), so a reset shows at once.
                // A changed ble_console can end the console, so the list is dropped instead of read. The same holds
                // for a batch that sent commands while the closing CONFIG failed: the panel state is unknown.
                if (result.config != null && "ble_console" !in result.applied) readConfigChanged(keepMessage = true)
                else if (commands.isNotEmpty()) configEditorState = configEditorState.copy(changed = null)
            }
        }
    }

    /** Sends `CONFIG CHANGED` and keeps the keys of the reply for the `Changed only` filter. */
    private fun readConfigChanged(keepMessage: Boolean = false) {
        stopBleScan()
        configEditorState = if (keepMessage) configEditorState.copy(isBusy = true)
        else configEditorState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send("CONFIG CHANGED") { reply ->
            if (showConfigEditor) {
                val failure = when (reply) {
                    is ConsoleReply.Frame -> try {
                        val parsed = ConfigChangedReply.parse(reply.lines)
                        calibReadLog.record(CalibrationReadLog.Part.CONFIG_CHANGED, System.currentTimeMillis())
                        configEditorState = configEditorState.copy(isBusy = false, changed = parsed)
                        null
                    } catch (e: ParseException) {
                        "CONFIG CHANGED nicht lesbar: ${e.line.take(60)}"
                    }
                    else -> "CONFIG CHANGED lesen fehlgeschlagen"
                }
                if (failure != null) {
                    // After a batch the failure text joins the batch summary and keeps its error state.
                    val message = if (keepMessage) listOfNotNull(configEditorState.message, failure).joinToString(". ") else failure
                    configEditorState = configEditorState.copy(
                        isBusy = false, changed = null, message = message,
                        isError = if (keepMessage) configEditorState.isError else true
                    )
                }
            }
        }
    }

    private fun closeChime() {
        consoleClient.cancel()
        pendingConsoleAction = null
        chimeState = ChimeState()
        showChime = false
        showHealth = true
    }

    /** Sends `STATUS` after a tap and shows the mute state of the `POWER` line. */
    private fun readChimeState() {
        stopBleScan()
        chimeState = chimeState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(ChimeCommand.STATUS) { reply -> chimeState = chimeStateAfterStatus(reply, null) }
    }

    /** Sends `MUTE <0|1>`, then `STATUS` to confirm the state. */
    private fun setMute(on: Boolean) {
        stopBleScan()
        chimeState = chimeState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(ChimeCommand.mute(on)) { reply ->
            val failure = ChimeCommand.failureText(reply) { BleConsoleClient.errorText(it) }
            if (failure != null) {
                chimeState = chimeState.copy(isBusy = false, isError = true, message = failure)
            } else {
                consoleClient.send(ChimeCommand.STATUS) { status -> chimeState = chimeStateAfterStatus(status, on) }
            }
        }
    }

    private fun chimeStateAfterStatus(reply: ConsoleReply, expected: Boolean?): ChimeState {
        if (reply !is ConsoleReply.Frame) {
            return chimeState.copy(isBusy = false, isError = true, reminder = null, alertMask = null, ackedMask = null, snoozeSeconds = null, message = BleConsoleClient.errorText(reply))
        }
        return try {
            val status = StatusReply.parse(reply.lines)
            status.muted?.let { MuteStateStore.save(applicationContext, it) }
            checkWindowNotifications(status)
            checkDriftNotifications(status)
            checkStuckNotifications(status)
            checkHeatNotifications(status)
            checkResetNotification(status)
            checkDryNotifications(status)
            checkReceptionNotifications(status)
            chimeState.copy(
                isBusy = false, isError = false, muted = status.muted ?: expected,
                reminder = status.chime?.let { ChimeText.reminder(it) },
                alertMask = status.alertMask, ackedMask = status.ackedMask, snoozeSeconds = status.chime?.snoozeSeconds,
                message = if (expected != null) "Stumm ${if (expected) "an" else "aus"}" else null
            )
        } catch (e: ParseException) {
            chimeState.copy(isBusy = false, isError = true, reminder = null, alertMask = null, ackedMask = null, snoozeSeconds = null, message = "Antwort nicht lesbar: ${e.line.take(80)}")
        }
    }

    /** Sends `SNOOZE <M>` after a tap, then `STATUS`; the result text stays visible after the read. */
    private fun snoozeChime(minutes: Int) {
        stopBleScan()
        chimeState = chimeState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(ChimeCommand.snooze(minutes)) { reply ->
            val failure = ChimeCommand.failureText(reply) { BleConsoleClient.errorText(it) }
            if (failure != null) {
                chimeState = chimeState.copy(isBusy = false, isError = true, message = failure)
            } else {
                val text = ChimeCommand.okText((reply as ConsoleReply.Status).line)
                consoleClient.send(ChimeCommand.STATUS) { status ->
                    val next = chimeStateAfterStatus(status, null)
                    chimeState = if (!next.isError) next.copy(message = text) else next.copy(message = "$text; ${next.message}")
                }
            }
        }
    }

    /** Sends `ACK ALL` after a tap, then `STATUS`; the result text stays visible after the read. */
    private fun acknowledgeAll() {
        stopBleScan()
        chimeState = chimeState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(AckCommand.ALL) { reply ->
            val text = AckCommand.resultText(reply)
            val ok = (reply as? ConsoleReply.Status)?.line?.startsWith("OK ACK") == true
            consoleClient.send(ChimeCommand.STATUS) { status ->
                val next = chimeStateAfterStatus(status, null)
                chimeState = if (!next.isError) next.copy(isError = !ok, message = text)
                else next.copy(message = "$text; ${next.message}")
            }
        }
    }

    /** Sends `BEEP <bit>` after a tap. */
    private fun testChime(bit: Int) {
        stopBleScan()
        chimeState = chimeState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(ChimeCommand.beep(bit)) { reply ->
            val failure = ChimeCommand.failureText(reply) { BleConsoleClient.errorText(it) }
            chimeState = chimeState.copy(
                isBusy = false, isError = failure != null,
                message = failure ?: ChimeCommand.okText((reply as ConsoleReply.Status).line)
            )
        }
    }

    private fun closeBackup() {
        backupLoadJob?.cancel()
        consoleClient.cancel()
        pendingConsoleAction = null
        backupState = ConfigBackupState()
        showBackup = false
        showHealth = true
    }

    /** Sends `CONFIG` after a tap and shares the values as a `config.ini` text. */
    private fun saveBackup() {
        backupLoadJob?.cancel()
        stopBleScan()
        backupState = backupState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send("CONFIG") { reply ->
            if (reply !is ConsoleReply.Frame) {
                backupState = backupState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
                return@send
            }
            val parsed = PanelConfig.parseConfigReply(reply.lines)
            if (parsed.text.isEmpty()) {
                backupState = backupState.copy(isBusy = false, isError = true, message = "Antwort enthält keine Werte")
                return@send
            }
            val text = ConfigBackup.render(PanelConfig.parseText(parsed.text).values)
            lifecycleScope.launch {
                val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, reply, System.currentTimeMillis()) }
                if (info != null) {
                    panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                    configState = ConfigReadState(info = info)
                }
            }
            val note = if (parsed.source == "SD") null else "Das Panel nutzt Standardwerte (keine Karte). Die Datei hält diese."
            // The saved read replaces the cached values, so a loaded review is stale.
            backupState = backupState.copy(isBusy = false, isError = false, message = note, plan = null, fileName = null, needsRead = false)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, ConfigBackup.FILE_NAME)
                putExtra(Intent.EXTRA_TITLE, ConfigBackup.FILE_NAME)
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, "config.ini sichern"))
        }
    }

    private fun pickBackupFile() {
        if (backupState.isBusy) return
        if (configState.info == null || backupState.needsRead) {
            backupState = backupState.copy(isError = true, message = "Erst CONFIG lesen (Save backup oder Read panel config)")
            return
        }
        backupFileLauncher.launch(arrayOf("*/*"))
    }

    /** Reads the picked file (8192 bytes at most) and opens the restore review. Nothing is sent yet. */
    private fun loadBackupFile(uri: android.net.Uri) {
        if (backupState.isBusy) return
        backupLoadJob?.cancel()
        val current = panelConfig.values // read on the main thread
        backupLoadJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readCapped(ConfigBackup.MAX_BYTES + 1) }
                        ?: return@withContext Result.failure<ConfigRestorePlan>(IllegalStateException("Datei nicht lesbar"))
                    Result.success(ConfigRestorePlan.build(ConfigBackup.parse(bytes), current))
                } catch (e: ConfigBackupException) {
                    Result.failure(e)
                } catch (e: Exception) {
                    Result.failure(IllegalStateException("Datei nicht lesbar"))
                }
            }
            val name = uri.lastPathSegment?.substringAfterLast('/')
            backupState = result.fold(
                onSuccess = { backupState.copy(plan = it, fileName = name, isError = false, message = null) },
                onFailure = {
                    val text = (it as? ConfigBackupException)?.reason ?: it.message ?: "Datei nicht lesbar"
                    backupState.copy(plan = null, fileName = null, isError = true, message = "Backup abgelehnt: $text")
                }
            )
        }
    }

    /** Sends the changed keys as `SET` in batch order (`ble_console` last), then `CONFIG`. The first `ERR` stops it. */
    private fun applyBackup() {
        val plan = backupState.plan ?: return
        if (!plan.canRestore(panelConfig.canWrite)) return
        backupLoadJob?.cancel()
        stopBleScan()
        backupState = backupState.copy(isBusy = true, isError = false, message = null, undoPreview = null) // a restore writes a new backup
        CalibrationBatch(plan.proposals).run(consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    }
                }
            }
            val ok = result.failure == null && !result.configFailed
            // The panel values changed or are unknown, so the old review is stale.
            backupState = backupState.copy(
                isBusy = false, isError = !ok, message = result.summary,
                plan = if (result.applied.isNotEmpty() || ok) null else backupState.plan,
                // A stop after applied keys leaves the cached values behind the panel until the next CONFIG read.
                needsRead = result.config == null && result.applied.isNotEmpty()
            )
        }
    }

    /**
     * Sends `CONFIG BACKUP` and opens the undo confirmation with its keys. `ERR NO_BACKUP` and an empty list switch the
     * button off; `ERR BAD_ARG`, an unknown command or an unreadable frame (an older firmware) open the old confirmation.
     */
    private fun requestUndoPreview() {
        backupLoadJob?.cancel()
        stopBleScan()
        backupState = backupState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(ConfigBackupReply.COMMAND) { reply ->
            // A reply after closeBackup must not write into the reset screen state.
            if (!showBackup) return@send
            val preview = when (reply) {
                is ConsoleReply.Frame -> UndoPreview.fromLines(reply.lines)
                is ConsoleReply.Status -> UndoPreview.fromStatus(reply.line)
                else -> {
                    // A lost link or a corrupt reply says nothing about the backup, so no confirmation opens.
                    backupState = backupState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
                    return@send
                }
            }
            val failed = (preview as? UndoPreview.Failed)?.line
            backupState = backupState.copy(
                isBusy = false, undoPreview = preview, confirmingUndo = preview.opensConfirmation,
                isError = failed != null,
                message = when {
                    failed != null -> ConfigRestore.resultText(failed)
                    preview == UndoPreview.NothingToUndo -> "Kein Backup, das sich vom Panel unterscheidet"
                    else -> null
                }
            )
        }
    }

    /** Sends `CONFIG RESTORE` after the confirmation, then `CONFIG` so the cached values follow the panel. */
    private fun undoLastConfigChange() {
        backupLoadJob?.cancel()
        stopBleScan()
        backupState = backupState.copy(isBusy = true, isError = false, message = null, confirmingUndo = false, undoPreview = null)
        consoleClient.send(ConfigRestore.COMMAND) { reply ->
            val line = (reply as? ConsoleReply.Status)?.line
            if (line == null || !ConfigRestore.succeeded(line)) {
                val text = line?.let { ConfigRestore.resultText(it) } ?: BleConsoleClient.errorText(reply)
                backupState = backupState.copy(isBusy = false, isError = true, message = text)
                return@send
            }
            consoleClient.send(CONSOLE_CONFIG) { config ->
                lifecycleScope.launch {
                    // The cache and `panelConfig` follow the panel before the screen reports the result.
                    var stored = false
                    if (config is ConsoleReply.Frame) {
                        val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, config, System.currentTimeMillis()) }
                        if (info != null) {
                            panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                            configState = ConfigReadState(info = info)
                            stored = true
                        }
                    }
                    // A reply after closeBackup must not write into the reset screen state.
                    if (!showBackup) return@launch
                    // The loaded review compares against the old values, so it is stale now.
                    backupState = backupState.copy(
                        isBusy = false, isError = false, plan = null, fileName = null,
                        message = ConfigRestore.resultText(line) + if (stored) "" else ". CONFIG lesen fehlgeschlagen",
                        needsRead = !stored
                    )
                }
            }
        }
    }

    private fun closeCalibration() {
        stopSaltWatch(SaltProgress.StopReason.VIEW_CLOSED)
        consoleClient.cancel()
        pendingConsoleAction = null
        calibState = CalibrationState(reference = calibState.reference, frsiRoom = calibState.frsiRoom, frsiWall = calibState.frsiWall, frsiHours = calibState.frsiHours, spreadHours = calibState.spreadHours, checks = calibState.checks, checkResults = calibState.checkResults, age = calibState.age, ageError = calibState.ageError)
        showCalib = false
        showHealth = true
    }

    /** Runs [action] after the Bluetooth permissions; the action sends console commands. */
    private fun withConsolePermission(action: () -> Unit) {
        if (backupState.isBusy || calibState.isBusy || chimeState.isBusy || weekState.isReading || tailState.isReading || daysState.isReading || panelHistory.isReading || eventState.isReading || rejectsState.isBusy || finderState.isBusy || setupState.isBusy || slotState.isBusy || alertLimitState.isBusy || configEditorState.isBusy || consoleClient.isRunning) return
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            pendingConsoleAction = action
            if (showEvents) eventState = EventLogState(isReading = true)
            else if (!hasOpenConsoleScreen() && alertCausesPending) alertCausesState = AlertCausesState(isReading = true)
            else if (!hasOpenConsoleScreen()) recentEventState = EventLogState(isReading = true)
            else if (showRejects) rejectsState = RejectsState(isReading = true)
            else if (showHistory) panelHistory = PanelHistoryState(isReading = true)
            else if (showWeek) weekState = WeekState(isReading = true)
            else if (showTail) tailState = TailState(isReading = true)
            else if (showDays) daysState = DaysState(isReading = true)
            else if (showSetup) setupState = setupState.copy(isBusy = true, message = null)
            else if (showFinder) finderState = finderState.copy(isBusy = true, message = null)
            else if (showAlertLimits) alertLimitState = alertLimitState.copy(isBusy = true, message = null)
            else if (showConfigEditor) configEditorState = configEditorState.copy(isBusy = true, message = null)
            else if (showSlots) slotState = slotState.copy(isBusy = true, message = null)
            else if (showChime) chimeState = chimeState.copy(isBusy = true, message = null)
            else if (showBackup) backupState = backupState.copy(isBusy = true, message = null)
            else calibState = calibState.copy(isBusy = true, message = null)
            consolePermissionLauncher.launch(needed.toTypedArray())
            return
        }
        action()
    }

    /** Sends `CALIB N` after a tap; the proposals that the key range rejects never reach the list. */
    private fun readCalibration() {
        if (calibState.reference !in 0..SaltCommand.MAX_SENSOR) return
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = null, reply = null, selected = emptySet())
        consoleClient.send("CALIB ${calibState.reference}") { reply ->
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    val parsed = CalibrationReply.parse(reply.lines)
                    calibState.copy(isBusy = false, reply = parsed, selected = parsed.proposals.map { it.key }.toSet())
                } catch (e: ParseException) {
                    calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> calibState.copy(
                    isBusy = false, isError = true,
                    message = if (reply.line.startsWith("ERR READ_ONLY")) CalibrationBatch.failureText(reply.line)
                    else BleConsoleClient.errorText(reply)
                )
                else -> calibState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
            }
        }
    }

    private val saltProgress = SaltProgress()
    private var saltWatchJob: Job? = null

    /** Counts each start of the watch; a reply of an older run never counts for a newer one. */
    private var saltWatchRun = 0

    /** Text of the salt watch for the screen: the count while it runs, the stop reason after a stop. */
    private fun saltWatchText(): String {
        val reason = when (saltProgress.stopReason) {
            null, SaltProgress.StopReason.COMPLETED -> return saltProgress.text
            SaltProgress.StopReason.TIMEOUT -> "nach 8 Stunden beendet"
            SaltProgress.StopReason.LINK_LOST -> "Verbindung verloren"
            SaltProgress.StopReason.REPLY_FAILED -> "Panel antwortet mit Fehler"
            SaltProgress.StopReason.USER -> "vom Benutzer beendet"
            SaltProgress.StopReason.VIEW_CLOSED -> "Ansicht geschlossen"
        }
        return "${saltProgress.text}. Beobachtung beendet: $reason."
    }

    /** Starts the salt watch: `HISTORY N 6` every 10 minutes (`HISTORY N` for an older firmware); at 6 stable hours `SALT N` follows. */
    private fun startSaltWatch(magnesium: Boolean) {
        val n = calibState.reference
        if (n !in 0..SaltCommand.MAX_SENSOR || saltProgress.isRunning) return
        saltWatchRun++
        val run = saltWatchRun
        saltProgress.start()
        calibState = calibState.copy(isWatching = true, isError = false, message = null, watchText = saltWatchText())
        saltWatchJob?.cancel()
        saltWatchJob = lifecycleScope.launch {
            while (saltProgress.shouldPoll()) {
                // Wait for a free console, then poll once and wait one interval from this poll.
                while (saltProgress.shouldPoll() && (consoleClient.isRunning || calibState.isBusy)) delay(2_000L)
                if (!saltProgress.shouldPoll()) break
                pollSaltWatch(n, magnesium, run)
                // A reply that arrives at once can end the watch before `saltWatchJob` holds this job.
                if (!saltProgress.isRunning) break
                delay(SaltProgress.INTERVAL_SECONDS * 1000L)
            }
            finishSaltWatch()
        }
    }

    private fun pollSaltWatch(sensor: Int, magnesium: Boolean, run: Int) {
        stopBleScan()
        consoleClient.send(saltProgress.historyLine(sensor)) { reply ->
            if (run != saltWatchRun || !saltProgress.isRunning) return@send
            // Older firmware: repeat the tick once with the full `HISTORY N`.
            if (reply is ConsoleReply.Status && saltProgress.fallBackToFullHistory(reply.line)) {
                pollSaltWatch(sensor, magnesium, run)
                return@send
            }
            saltProgress.record(reply, sensor)
            if (saltProgress.isReady && saltProgress.isRunning) {
                saltProgress.stop(SaltProgress.StopReason.COMPLETED)
                saltWatchJob?.cancel()
                finishSaltWatch()
                readSalt(magnesium)
            } else {
                calibState = calibState.copy(watchText = saltWatchText(), isWatching = saltProgress.isRunning)
                if (!saltProgress.isRunning) saltWatchJob?.cancel()
            }
        }
    }

    private fun finishSaltWatch() {
        calibState = calibState.copy(isWatching = false, watchText = saltWatchText())
    }

    /** Ends the salt watch for [reason]. The first reason stays. */
    private fun stopSaltWatch(reason: SaltProgress.StopReason) {
        if (!saltProgress.isRunning) return
        saltProgress.stop(reason)
        saltWatchJob?.cancel()
        saltWatchJob = null
        if (reason != SaltProgress.StopReason.VIEW_CLOSED) finishSaltWatch()
    }

    /** Sends `SALT N` or `SALT N MGCL2` after a tap. With both checks of one sensor, the two-point result follows. */
    private fun readSalt(magnesium: Boolean) {
        stopBleScan()
        val n = calibState.reference
        if (n !in 0..SaltCommand.MAX_SENSOR) return
        val line = SaltCommand.line(n, magnesium)
        calibState = calibState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(line) { reply ->
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    val salt = SaltReply.parse(reply.lines)
                    val expected = if (n == 0) "onboard" else "slot$n"
                    val name = when (val o = salt.outcome) {
                        is SaltReply.Outcome.Measured -> o.measurement.name
                        is SaltReply.Outcome.Skipped -> o.name
                        is SaltReply.Outcome.Unstable -> o.name
                    }
                    if (calibState.reference != n) {
                        calibState.copy(isBusy = false) // another sensor was picked meanwhile: drop the late reply
                    } else if (name != expected) {
                        calibState.copy(isBusy = false, isError = true, message = "Antwort gehört zu $name, nicht zu $expected")
                    } else if (magnesium) {
                        calibReadLog.record(CalibrationReadLog.Part.SALT_MAGNESIUM, System.currentTimeMillis())
                        calibState.copy(isBusy = false, mgCl2 = salt)
                    } else {
                        calibReadLog.record(CalibrationReadLog.Part.SALT, System.currentTimeMillis())
                        calibState.copy(isBusy = false, naCl = salt)
                    }
                } catch (e: ParseException) {
                    calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> calibState.copy(isBusy = false, isError = true, message = SaltText.status(reply.line))
                else -> calibState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `BATTERY CAL <mV>` with the typed voltage after a tap. No config change. */
    private fun readBatteryCal() {
        val mv = BatteryCalCommand.parseMillivolts(calibState.batteryMeasuredText) ?: return
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = null, batteryCal = null)
        consoleClient.send(BatteryCalCommand.line(mv)) { reply ->
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    val parsed = BatteryCalReply.parse(reply.lines)
                    // The user typed another value meanwhile: the reply belongs to the old input.
                    if (parsed.measured != BatteryCalCommand.parseMillivolts(calibState.batteryMeasuredText)) calibState.copy(isBusy = false)
                    else calibState.copy(isBusy = false, batteryCal = parsed)
                } catch (e: ParseException) {
                    calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> calibState.copy(isBusy = false, isError = true, message = BatteryCalText.status(reply.line))
                else -> calibState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `SET battery_offset_mv=<N>`, then `CONFIG`, after a tap on `Apply battery offset`. */
    private fun applyBatteryCal() {
        val reply = calibState.batteryCal ?: return
        val changes = reply.changes(panelConfig.values)
        if (changes.isEmpty()) return
        runBatch(changes, clearReply = false)
    }

    /** Sends `FRSI R W` (with the window `H` unless it is 6) after a tap. */
    private fun readFrsi() {
        val room = calibState.frsiRoom
        val wall = calibState.frsiWall
        val hours = calibState.frsiHours
        if (room !in 0..SaltCommand.MAX_SENSOR || wall !in 1..SaltCommand.MAX_SENSOR || room == wall) return
        if (hours !in FrsiCommand.MIN_HOURS..FrsiCommand.MAX_HOURS) return
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = null, frsi = null)
        consoleClient.send(FrsiCommand.line(room, wall, hours)) { reply ->
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    calibState.copy(isBusy = false, frsi = FrsiReply.parse(reply.lines), frsiReplyHours = hours)
                } catch (e: ParseException) {
                    calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                is ConsoleReply.Status -> calibState.copy(isBusy = false, isError = true, message = FrsiText.status(reply.line, hours))
                else -> calibState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /**
     * Sends `SPREAD` or `SPREAD <H>` after a tap. A lost link shows the text of [BleConsoleClient.errorText]. A panel
     * firmware that answers `ERR BAD_ARG` to a window above 6 h gets one more request with 6 h and the update text.
     */
    private fun readSpread(hours: Int = calibState.spreadHours, note: String? = null) {
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = note, spread = null, spreadHours = hours)
        consoleClient.send(SpreadCommand.lineFor(hours)) { reply ->
            if (reply is ConsoleReply.Status && SpreadCommand.isQuick(hours) && SpreadCommand.isOldFirmwareQuick(reply.line)) {
                readSpread(SpreadCommand.DEFAULT_HOURS, SpreadCommand.QUICK_OLD_FIRMWARE_TEXT)
                return@send
            }
            if (reply is ConsoleReply.Status && SpreadCommand.isOldFirmware(hours, reply.line)) {
                readSpread(SpreadCommand.DEFAULT_HOURS, SpreadCommand.OLD_FIRMWARE_TEXT)
                return@send
            }
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    calibState.copy(isBusy = false, spread = SpreadReply.parse(reply.lines), spreadReplyHours = hours)
                        .also { calibReadLog.record(CalibrationReadLog.Part.SPREAD, System.currentTimeMillis()) }
                } catch (e: ParseException) {
                    calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> calibState.copy(isBusy = false, isError = true, message = listOfNotNull(note, BleConsoleClient.errorText(reply)).joinToString(". "))
            }
        }
    }

    /**
     * Sends the two `SET` commands of one `SPREAD` proposal, then `SPREAD` again. The first `ERR` stops the chain;
     * `ERR READ_ONLY` shows the text for `ble_console` 1.
     */
    private fun applySpread(proposal: SpreadReply.Proposal) {
        val oldValues = panelConfig.values // before the first SET
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = null)
        val appliedKeys = mutableListOf<CalibrationProposal>()
        fun fail(text: String) {
            // The SET commands that went through already changed the panel.
            if (appliedKeys.isNotEmpty() && !SpreadCommand.isQuick(calibState.spreadReplyHours)) recordCheck(CalibrationCheckRecord.Source.SPREAD, calibState.spreadReplyHours, appliedKeys, oldValues)
            calibState = calibState.copy(isBusy = false, isError = true, message = text)
        }
        val proposals = listOf(
            CalibrationProposal(proposal.tempKey, proposal.tempOffset.toString()),
            CalibrationProposal(proposal.rhKey, proposal.rhOffset.toString())
        )
        fun step(commands: List<String>) {
            if (commands.isEmpty()) {
                val hours = calibState.spreadReplyHours
                // The later check of a Quick apply has no 1 h window to re-read, so only the hour windows record one.
                if (!SpreadCommand.isQuick(hours)) recordCheck(CalibrationCheckRecord.Source.SPREAD, hours, appliedKeys, oldValues)
                consoleClient.send(SpreadCommand.lineFor(hours)) { reply ->
                    calibState = when (reply) {
                        is ConsoleReply.Frame -> try {
                            calibState.copy(
                                isBusy = false, isError = false, message = "Übernommen: ${proposal.tempKey}, ${proposal.rhKey}",
                                spread = SpreadReply.parse(reply.lines)
                            ).also { calibReadLog.record(CalibrationReadLog.Part.SPREAD, System.currentTimeMillis()) }
                        } catch (e: ParseException) {
                            calibState.copy(isBusy = false, isError = true, message = "Antwort nicht lesbar: ${e.line.take(80)}")
                        }
                        else -> calibState.copy(isBusy = false, isError = true, message = BleConsoleClient.errorText(reply))
                    }
                    readCalibAge()
                }
                return
            }
            consoleClient.send(commands.first()) { reply ->
                val status = (reply as? ConsoleReply.Status)?.line
                when {
                    status != null && status.startsWith("OK") -> {
                        proposals.firstOrNull { commands.first() == "SET ${it.key}=${it.value}" }?.let { appliedKeys.add(it) }
                        step(commands.drop(1))
                    }
                    status != null -> fail(CalibrationBatch.failureText(status))
                    else -> fail(CalibrationBatch.UNKNOWN_STATE)
                }
            }
        }
        step(proposal.setCommands)
    }

    /** Stores the check record of a clean apply and drops the old verdict of its sensors. */
    private fun recordCheck(source: CalibrationCheckRecord.Source, argument: Int, applied: List<CalibrationProposal>, old: Map<String, String>) {
        calibChecks.recordApplied(source, argument, applied, old)
        val sensors = applied.mapNotNull { CalibrationCheckRecord.sensorName(it.key) }.toSet()
        calibState = calibState.copy(checks = calibChecks.records(), checkResults = calibState.checkResults - sensors)
    }

    /** `Too early: <h> h` without a console command. Returns true when the check must wait. */
    private fun showCheckTooEarly(sensor: String): Boolean {
        val record = calibChecks.record(sensor)
        if (record == null) {
            calibState = calibState.copy(checks = calibChecks.records())
            return true
        }
        val wait = CalibrationCheck.hoursToWait(record, calibChecks.nowMs()) ?: return false
        calibState = calibState.copy(checkResults = calibState.checkResults + (sensor to CalibrationCheckResult.TooEarly(wait)))
        return true
    }

    /** Sends the command of the stored apply again and compares the reply with the limits. Runs only after a tap. */
    private fun runCheck(sensor: String) {
        val record = calibChecks.record(sensor) ?: return
        val line = record.commandLine ?: return
        stopBleScan()
        calibState = calibState.copy(isBusy = true, isError = false, message = null)
        consoleClient.send(line) { reply ->
            val result: CalibrationCheckResult = when (reply) {
                is ConsoleReply.Frame -> try {
                    val now = calibChecks.nowMs()
                    when (record.source) {
                        CalibrationCheckRecord.Source.CALIB -> CalibrationCheck.evaluate(record, now, calib = CalibrationReply.parse(reply.lines))
                        CalibrationCheckRecord.Source.SPREAD -> CalibrationCheck.evaluate(record, now, spread = SpreadReply.parse(reply.lines))
                        CalibrationCheckRecord.Source.SALT -> CalibrationCheck.evaluate(record, now, salt = SaltReply.parse(reply.lines))
                    }
                } catch (e: ParseException) {
                    CalibrationCheckResult.Unavailable("Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> CalibrationCheckResult.Unavailable(BleConsoleClient.errorText(reply))
            }
            calibState = calibState.copy(isBusy = false, checkResults = calibState.checkResults + (sensor to result))
        }
    }

    /** Sends `SET wall_frsi_pct=<N>`, then `CONFIG`. */
    private fun applyFrsi() {
        val proposal = calibState.frsi?.proposal ?: return
        runBatch(listOf(proposal), clearReply = false)
    }

    /** Sends the selected proposals as `SET`, then `CONFIG`. The first `ERR` stops the batch and skips `CONFIG`. */
    private fun applyCalibration() {
        runBatch(calibState.chosen, clearReply = true, source = CalibrationCheckRecord.Source.CALIB, argument = calibState.reference)
    }

    /** Sends `SET` for the gain, `SET` for the offset, then `CONFIG`. */
    private fun applyTwoPoint() {
        val current = panelConfig.values.takeIf { it.isNotEmpty() }
        val result = TwoPointCalibration.evaluate(calibState.naCl, calibState.mgCl2, current).result ?: return
        val measured = (calibState.naCl?.outcome as? SaltReply.Outcome.Measured)?.measurement?.name
        val sensor = measured?.let { CalibrationCheckRecord.sensorNumber(it) }
        runBatch(result.proposals, clearReply = false, source = sensor?.let { CalibrationCheckRecord.Source.SALT }, argument = sensor ?: 0)
    }

    private fun runBatch(chosen: List<CalibrationProposal>, clearReply: Boolean, source: CalibrationCheckRecord.Source? = null, argument: Int = 0) {
        if (chosen.isEmpty()) return
        val oldValues = panelConfig.values // before the first SET
        stopBleScan()
        calibState = calibState.copy(isBusy = true, message = null)
        CalibrationBatch(chosen).run(consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    }
                }
            }
            // The values changed on the panel, so the old proposals and salt checks are stale. A new read gives fresh ones.
            val ok = result.failure == null && !result.configFailed
            val changed = result.applied.isNotEmpty()
            if (source != null && changed) { // a later failed SET leaves the earlier applied keys on the panel
                recordCheck(source, argument, chosen.filter { it.key in result.applied }, oldValues)
            }
            calibState = calibState.copy(
                isBusy = false, message = result.summary, isError = !ok,
                reply = if (changed || (clearReply && result.failure == null)) null else calibState.reply,
                selected = if (changed || (clearReply && result.failure == null)) emptySet() else calibState.selected,
                naCl = if (changed) null else calibState.naCl,
                mgCl2 = if (changed) null else calibState.mgCl2,
                frsi = if (changed) null else calibState.frsi,
                batteryCal = if (changed) null else calibState.batteryCal
            )
            if (changed) readCalibAge()
        }
    }

    private lateinit var calibAgeNotice: CalibrationAgeNotice

    /** Posts `Calibrate <name>` for each sensor above `calib_max_age_d` days (default 365, 0 is off), at most once in 30 days; a tap opens the calibration. */
    private fun checkCalibrationAgeNotifications(rows: List<com.rlcdpanel.phone.protocol.CalibrationAgeRow>) {
        for (alert in calibAgeNotice.plan(rows, { CalibrationAgeNotice.sensorName(it, panelConfig) }, panelConfig.calibMaxAgeDays)) {
            val posted = postVentilationNotification(
                title = "RLCD Alarm",
                message = alert.message,
                notificationId = alert.notificationId,
                openCalibration = true
            )
            if (posted) calibAgeNotice.markPosted(alert)
        }
    }

    /** Sends `CALIB AGE` and stores the rows; a failure keeps the old rows and shows the reason. */
    private fun readCalibAge() {
        if (consoleClient.isRunning) return
        consoleClient.send(CalibrationAgeReply.COMMAND) { reply ->
            calibState = when (reply) {
                is ConsoleReply.Frame -> try {
                    val rows = CalibrationAgeReply.parse(reply.lines)
                    checkCalibrationAgeNotifications(rows)
                    runCatching { saveWidgetCalibrationDue(rows) }
                    calibReadLog.record(CalibrationReadLog.Part.CALIB_AGE, System.currentTimeMillis())
                    calibState.copy(age = rows, ageError = null)
                } catch (e: ParseException) {
                    calibState.copy(ageError = "Alter nicht lesbar: ${e.line.take(80)}")
                }
                else -> calibState.copy(ageError = BleConsoleClient.errorText(reply))
            }
        }
    }

    private fun closeSensorHealth() {
        consoleClient.cancel()
        healthState = SensorHealthState()
        lastRejects = null
        clockState = ClockState()
        rtcTrimState = RtcTrimState()
        versionState = VersionState()
        crashState = CrashState()
        crashReadPending = false
        selfTestState = SelfTestRunState()
        receptionState = ReceptionStripState()
        // The age rows belong to this panel link; the diagnostics report must not show them after the health view closes.
        calibState = calibState.copy(age = null, ageError = null)
        configState = configState.copy(isReading = false, message = null)
        showHealth = false
        if (!scanPermissionDenied && !BleScanService.isScanning.value) ensurePermissionAndStart()
    }

    /** Sends [command] (`STATUS` or `CONFIG`) only after a tap on a button. */
    private fun ensureConsolePermissionAndRead(command: String) {
        if (healthState.isReading || configState.isReading || clockState.isBusy || rtcTrimState.isBusy || versionState.isBusy || crashState.isBusy || selfTestState.isBusy || receptionState.isBusy || consoleClient.isRunning) return
        pendingConsoleCommand = command
        if (command == CONSOLE_STATUS) rtcTrimState = RtcTrimState()
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            markConsoleReading(command)
            consolePermissionLauncher.launch(needed.toTypedArray())
            return
        }
        runConsoleCommand(command)
    }

    private fun markConsoleReading(command: String) {
        if (command == CONSOLE_VERSION) {
            versionState = VersionState(isBusy = true)
        } else if (command == CONSOLE_CRASH) {
            crashState = CrashState(isBusy = true)
        } else if (command == CONSOLE_RECEPTION) {
            receptionState = ReceptionStripState(isBusy = true)
        } else if (command == CONSOLE_SELFTEST) {
            selfTestState = SelfTestRunState(isBusy = true)
        } else if (command == CONSOLE_RTC_TRIM) {
            rtcTrimState = RtcTrimState(isBusy = true)
        } else if (command == CONSOLE_TIME || command == CONSOLE_TIME_SET) {
            clockState = ClockState(isBusy = true)
        } else if (command == CONSOLE_CONFIG) {
            configState = configState.copy(isReading = true, message = null)
        } else {
            healthState = SensorHealthState(isReading = true)
        }
    }

    private fun runConsoleCommand(command: String) {
        when (command) {
            CONSOLE_CONFIG -> readPanelConfig()
            CONSOLE_VERSION -> readVersion()
            CONSOLE_CRASH -> readCrash()
            CONSOLE_SELFTEST -> runSelfTest()
            CONSOLE_RECEPTION -> readReception()
            CONSOLE_RTC_TRIM -> trimRtc()
            CONSOLE_TIME -> readClock()
            CONSOLE_TIME_SET -> syncClock()
            else -> readSensorHealth()
        }
    }

    /** Sends `VERSION` after a tap. A failed command is not repeated. */
    private fun readVersion() {
        stopBleScan()
        versionState = VersionState(isBusy = true)
        consoleClient.send(CONSOLE_VERSION) { reply ->
            versionState = when (reply) {
                is ConsoleReply.Frame -> try {
                    VersionState(reply = VersionReply.parse(reply.lines)).also { calibReadLog.record(CalibrationReadLog.Part.VERSION, System.currentTimeMillis()) }
                } catch (e: ParseException) {
                    VersionState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> VersionState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `CRASH` after a tap or after a reset notice. A failed command is not repeated. */
    private fun readCrash(note: String? = null) {
        stopBleScan()
        crashState = CrashState(isBusy = true, message = note)
        consoleClient.send(CrashReply.COMMAND) { reply ->
            crashState = CrashState(outcome = CrashReply.outcome(reply), message = note)
        }
    }

    /** Sends `CRASH CLEAR` after the confirmation, then `CRASH` so the shown record follows the panel. */
    private fun clearCrash() {
        if (crashState.isBusy || consoleClient.isRunning) return
        if (!writeAllowed(CrashReply.CLEAR_COMMAND)) {
            crashState = crashState.copy(confirmingClear = false, message = CrashReply.READ_ONLY_TEXT)
            return
        }
        stopBleScan()
        crashState = crashState.copy(isBusy = true, confirmingClear = false, message = null)
        consoleClient.send(CrashReply.CLEAR_COMMAND) { reply ->
            val text = CrashReply.clearText(reply)
            if (CrashReply.cleared(reply)) {
                readCrash(note = text)
            } else {
                crashState = crashState.copy(isBusy = false, message = text)
            }
        }
    }

    /** Sends the `CRASH` read that a reset notice asked for, once, after the health read has ended. */
    private fun readPendingCrash() {
        if (!crashReadPending || !showHealth || crashState.isBusy) return
        // An older firmware has no CRASH command: the read stays off and the flag drops.
        if (!HelpReply.availability(consoleClient.help, CrashReply.COMMAND, panelConfig.bleConsole).isAvailable) { crashReadPending = false; return }
        crashReadPending = false
        readCrash()
    }

    /** Sends `RECEPTION` after a tap. A failed command is not repeated. */
    private fun readReception() {
        stopBleScan()
        receptionState = ReceptionStripState(isBusy = true)
        consoleClient.send(CONSOLE_RECEPTION) { reply ->
            receptionState = when (reply) {
                is ConsoleReply.Frame -> try {
                    ReceptionStripState(rows = ReceptionReply.parse(reply.lines), hasReply = true)
                } catch (e: ParseException) {
                    ReceptionStripState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> ReceptionStripState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `SELFTEST` after a tap. A failed command is not repeated. */
    private fun runSelfTest() {
        stopBleScan()
        selfTestState = SelfTestRunState(isBusy = true)
        consoleClient.send(CONSOLE_SELFTEST) { reply ->
            selfTestState = when (reply) {
                is ConsoleReply.Frame -> try {
                    SelfTestRunState(reply = SelfTestReply.parse(reply.lines))
                } catch (e: ParseException) {
                    SelfTestRunState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
                }
                else -> SelfTestRunState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `RTC TRIM` after a tap, then `STATUS` after an `OK`. A failed command is not repeated. */
    private fun trimRtc() {
        stopBleScan()
        rtcTrimState = RtcTrimState(isBusy = true)
        consoleClient.send(RtcTrimReply.COMMAND) { reply ->
            if (reply is ConsoleReply.Status) {
                rtcTrimState = RtcTrimState(message = SensorHealthText.trimResult(reply.line))
                if (reply.line.startsWith("OK")) readSensorHealth()
            } else {
                rtcTrimState = RtcTrimState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    /** Sends `TIME` after a tap. A failed command is not repeated. */
    private fun readClock() {
        stopBleScan()
        clockState = ClockState(isBusy = true)
        consoleClient.send("TIME") { reply -> clockState = clockResult(reply) }
    }

    /** Sends `TIME SET <phone time>` after a tap, then `TIME`. A failed command is not repeated. */
    private fun syncClock() {
        val text = PanelClock.format(System.currentTimeMillis())
        if (text == null) {
            clockState = ClockState(message = "Handy-Zeit außerhalb 2025 bis 2099")
            return
        }
        stopBleScan()
        clockState = ClockState(isBusy = true)
        consoleClient.send("TIME SET $text") { setReply ->
            if (setReply is ConsoleReply.Status && setReply.line.startsWith("OK")) {
                consoleClient.send("TIME") { reply ->
                    val result = clockResult(reply)
                    clockState = if (result.reply == null) {
                        result.copy(message = "Uhr gesetzt, Rücklesen fehlgeschlagen: ${result.message}")
                    } else result
                }
            } else {
                clockState = ClockState(message = clockError(setReply))
            }
        }
    }

    private fun clockResult(reply: ConsoleReply): ClockState = when (reply) {
        is ConsoleReply.Frame -> try {
            val r = PanelClock.parseTimeReply(reply.lines)
            ClockState(reply = r, offsetSeconds = r.epochMillis?.let { PanelClock.offsetSeconds(it, System.currentTimeMillis()) })
        } catch (e: ParseException) {
            ClockState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
        }
        else -> ClockState(message = clockError(reply))
    }

    private fun clockError(reply: ConsoleReply): String =
        if (reply is ConsoleReply.Status && reply.line.startsWith("ERR READ_ONLY")) "Set ble_console=2 to apply"
        else BleConsoleClient.errorText(reply).ifEmpty { "Panel meldet: Antwort unerwartet" }

    /** Reads `CONFIG`. A good reply replaces the cache; every other reply keeps the old cache. */
    private fun readPanelConfig() {
        stopBleScan()
        configState = configState.copy(isReading = true, message = null)
        consoleClient.send(CONSOLE_CONFIG) { reply ->
            // The file write syncs to flash, so it stays off the main thread.
            lifecycleScope.launch {
                val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, reply, System.currentTimeMillis()) }
                if (info != null) {
                    panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                    configState = ConfigReadState(info = info)
                } else {
                    val text = if (reply is ConsoleReply.Frame) "Panel liefert keine SD-Einstellungen" else BleConsoleClient.errorText(reply)
                    configState = configState.copy(isReading = false, message = "$text. Alter Stand bleibt erhalten.")
                }
            }
        }
    }

    private fun readSensorHealth() {
        // The telemetry scan stops, so the console scan and connection have the radio.
        stopBleScan()
        healthState = SensorHealthState(isReading = true)
        receptionState = ReceptionStripState()
        consoleClient.send(CONSOLE_STATUS) { reply ->
            applyStatusReply(reply)
            // readJumpAdvice sends the pending CRASH read when its EVENTS reply ends; without it the read starts here.
            if (reply is ConsoleReply.Frame && healthState.rows.isNotEmpty() && showHealth) readJumpAdvice() else readPendingCrash()
        }
    }

    /** Sends `EVENTS` after a good `STATUS` read and shows the jump guard advice. A failed read gives no advice. */
    private fun readJumpAdvice() {
        consoleClient.send("EVENTS") { reply ->
            if (showHealth && !healthState.isReading && reply is ConsoleReply.Frame) {
                try {
                    val log = EventsReply.parse(reply.lines)
                    healthState = healthState.copy(jumpAdvice = JumpAdvice.evaluate(log.rows, panelConfig, System.currentTimeMillis()))
                } catch (e: ParseException) {
                    // An unreadable EVENTS frame gives no advice.
                }
            }
            readPendingCrash()
        }
    }

    /** Sends `SET jump_limit_c=<value>`, then `CONFIG`, only after the tap on `Anwenden`. The first `ERR` stops it. */
    private fun applyJumpAdvice(advice: JumpAdvice) {
        if (!writeAllowed() || healthState.jumpBusy || healthState.isReading || consoleClient.isRunning) return
        stopBleScan()
        healthState = healthState.copy(jumpBusy = true, jumpMessage = null)
        CalibrationBatch(listOf(advice.proposal)).run(consoleClient::send) { result ->
            result.config?.let { frame ->
                lifecycleScope.launch {
                    val info = withContext(Dispatchers.IO) { ConfigCache.store(filesDir, frame, System.currentTimeMillis()) }
                    if (info != null) {
                        panelConfig = withContext(Dispatchers.IO) { PanelConfig.load(this@MainActivity) }
                        configState = ConfigReadState(info = info)
                    }
                }
            }
            val ok = result.failure == null && !result.configFailed
            // The limit changed or is unknown, so the old advice is stale. A new read gives a fresh one.
            healthState = healthState.copy(
                jumpBusy = false, jumpMessage = result.summary,
                jumpAdvice = if (result.applied.isNotEmpty() || ok) emptyList() else healthState.jumpAdvice
            )
        }
    }

    /** Stores the `STATUS` [reply] in the health state and refreshes the slot format badges. */
    private fun applyStatusReply(reply: ConsoleReply) {
        healthState = when (reply) {
            is ConsoleReply.Frame -> try {
                val status = StatusReply.parse(reply.lines)
                checkWindowNotifications(status)
                checkDriftNotifications(status)
                checkStuckNotifications(status)
                checkHeatNotifications(status)
                checkResetNotification(status)
                checkDryNotifications(status)
                checkReceptionNotifications(status)
                val limit = panelConfig.values["sensor_battery_limit_pct"]?.toDoubleOrNull()
                SensorHealthState(rows = SensorHealth.rows(status, limit), ntp = status.ntp, sdFreeMb = status.sdFreeMb, reset = status.reset, shtc3 = status.shtc3, memory = status.memory, rtc = status.rtc, noise = status.noise, runtime = status.runtime, awake = status.awake, status = status, measuredConfig = panelConfig.values).also { s ->
                    sourceBadges = s.rows.mapNotNull { r -> r.badge?.let { r.slot to it } }.toMap()
                }
            } catch (e: ParseException) {
                sourceBadges = emptyMap()
                SensorHealthState(message = "Antwort nicht lesbar: ${e.line.take(80)}")
            }
            else -> {
                sourceBadges = emptyMap()
                SensorHealthState(message = BleConsoleClient.errorText(reply))
            }
        }
    }

    private fun fetchWeatherIfNeeded() {
        if (outdoorSource is OutdoorSource.OpenMeteo) {
            val location = outdoorLocation
            // Cancel an older fetch, so a late reply cannot overwrite a newer one.
            weatherJob?.cancel()
            weatherJob = lifecycleScope.launch {
                val weather = OutdoorWeatherService.fetchCurrent(location)
                if (weather != null && OutdoorResolver.acceptFetched(location, outdoorLocation)) {
                    openMeteoClimate = weather
                    openMeteoLocation = location
                }
            }
        }
    }

    private fun saveOutdoorLocation(latitude: String, longitude: String, name: String): String? {
        return when (val result = locationStore.save(latitude, longitude, name)) {
            is LocationInput.Invalid -> result.message
            is LocationInput.Valid -> {
                if (result.location != outdoorLocation) {
                    val moved = !OutdoorResolver.isSamePlace(result.location, outdoorLocation)
                    outdoorLocation = result.location
                    if (outdoorSource is OutdoorSource.OpenMeteo) outdoorSource = result.location.toSource()
                    if (moved) {
                        // Drop the reading of the old place, so no advice uses it.
                        openMeteoClimate = null
                        openMeteoLocation = null
                        fetchWeatherIfNeeded()
                    }
                }
                showLocationDialog = false
                null
            }
        }
    }

    private fun toggleVentilationForFocusedRoom() {
        val current = roomStates[focusedRoomIndex] ?: RoomVentilationState()
        val newState = if (current.isVentilating) {
            RoomVentilationState(isVentilating = false, startMillis = null)
        } else {
            RoomVentilationState(isVentilating = true, startMillis = System.currentTimeMillis())
        }
        val updated = roomStates.toMutableMap()
        updated[focusedRoomIndex] = newState
        roomStates = updated
        persistRoomState(focusedRoomIndex, newState)
    }

    private fun persistRoomState(roomIndex: Int, state: RoomVentilationState) {
        prefs.edit()
            .putBoolean("is_vent_${roomIndex}", state.isVentilating)
            .putLong("start_ms_${roomIndex}", state.startMillis ?: 0L)
            .apply()
    }

    private fun restoreRoomStates() {
        val map = mutableMapOf<Int, RoomVentilationState>()
        for (i in 0 until TelemetryFrame.TOTAL_TILES) {
            val isVent = prefs.getBoolean("is_vent_${i}", false)
            val startMs = prefs.getLong("start_ms_${i}", 0L)
            // Drop a timer that is older than the maximum ventilation age (the app was away).
            val ageMs = System.currentTimeMillis() - startMs
            if (isVent && startMs > 0L && ageMs in 0..MAX_RESTORED_VENTILATION_MS) {
                map[i] = RoomVentilationState(isVentilating = true, startMillis = startMs)
            }
        }
        roomStates = map
    }

    private fun cycleOutdoorSource() {
        val totalTiles = BleScanService.snapshot.value?.frame?.tiles?.size ?: TelemetryFrame.TOTAL_TILES
        val nextSource = when (val src = outdoorSource) {
            is OutdoorSource.OpenMeteo -> {
                OutdoorSource.SensorSlot(
                    tileIndex = 1,
                    slotName = panelConfig.tileName(1)
                )
            }
            is OutdoorSource.SensorSlot -> {
                val nextIndex = src.tileIndex + 1
                if (nextIndex < totalTiles) {
                    OutdoorSource.SensorSlot(
                        tileIndex = nextIndex,
                        slotName = panelConfig.tileName(nextIndex)
                    )
                } else {
                    outdoorLocation.toSource()
                }
            }
        }
        outdoorSource = nextSource
        fetchWeatherIfNeeded()
    }

    private fun ensurePermissionAndStart() {
        val needed = mutableListOf<String>()
        val scanPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_SCAN
        } else {
            // SDK 26 to 30 hide BLE scan results without the location permission.
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (ContextCompat.checkSelfPermission(this, scanPermission) != PackageManager.PERMISSION_GRANTED) {
            needed.add(scanPermission)
        }
        // Ask for notifications once for each activity instance, so a denial does not re-prompt on each resume.
        if (!notificationPermissionAsked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            notificationPermissionAsked = true
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
            return
        }
        startBleScan()
    }

    private fun startBleScan() {
        BleScanService.start(this)
    }

    private fun stopBleScan() {
        BleScanService.stop(this)
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vibrateAlert() {
        if (NotificationPolicy.shouldSuppressVibration(this, panelConfig)) return
        getVibrator()?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0L, 250L, 120L, 250L, 120L, 250L), -1)
        )
    }

    private fun vibrateNotice() {
        if (NotificationPolicy.shouldSuppressVibration(this, panelConfig)) return
        getVibrator()?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0L, 150L, 100L, 150L), -1)
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "RLCD Meldungen",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alarme und Lüftungsempfehlungen"
                enableVibration(true)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    private fun checkWallNotifications(frame: TelemetryFrame) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val outdoorTile = WallText.outdoorTile(frame.tiles, panelConfig)
        for (tileIndex in 0 until WallWatch.TILE_COUNT) {
            val tile = frame.tiles.getOrNull(tileIndex)
            val rh = tile?.let { WallText.value(it, tileIndex, outdoorTile, panelConfig) }
            val result = wallWatch.update(tileIndex, rh)
            if (result is WallWatch.Result.Notify) {
                val name = panelConfig.tileName(tileIndex)
                val rounded = Math.round(result.rh).toInt()
                postVentilationNotification(
                    title = "RLCD Alarm",
                    message = "$name: Wand $rounded %",
                    notificationId = NOTIFICATION_ID_WALL_BASE + tileIndex
                )
            }
        }
    }

    /** Posts one notification for each window bit of `LATCH` that rose since the previous `STATUS` read. */
    private fun checkWindowNotifications(status: StatusReply) {
        for (tileIndex in windowWatch.update(status.latch?.window)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = WindowWatch.message(panelConfig.tileName(tileIndex)),
                notificationId = WindowWatch.notificationId(tileIndex)
            )
        }
    }

    /** Posts one notification for each weak signal bit of `LATCH` that rose since the previous `STATUS` read. */
    private fun checkReceptionNotifications(status: StatusReply) {
        for (notice in receptionNotice.plan(status, panelConfig.tileNames)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = notice.message,
                notificationId = notice.notificationId
            )
        }
    }

    /** Posts one notification for each dry air bit of `LATCH` that rose since the previous `STATUS` read. */
    private fun checkDryNotifications(status: StatusReply) {
        for (tileIndex in dryWatch.update(status.latch?.dry)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = DryWatch.message(panelConfig.tileName(tileIndex)),
                notificationId = DryWatch.notificationId(tileIndex)
            )
        }
    }

    /** Posts one notification for each drift bit of `LATCH` that rose since the previous `STATUS` read. A tap opens the calibration. */
    private fun checkDriftNotifications(status: StatusReply) {
        for (tileIndex in driftWatch.update(status.latch?.drift)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = DriftWatch.message(panelConfig.tileName(tileIndex)),
                notificationId = DriftWatch.notificationId(tileIndex),
                openCalibration = true
            )
        }
    }

    /** Posts one notification for each heat bit of `LATCH` that rose since the previous `STATUS` read. */
    private fun checkHeatNotifications(status: StatusReply) {
        for (tileIndex in heatWatch.update(status.latch?.heat)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = HeatWatch.message(panelConfig.tileName(tileIndex)),
                notificationId = HeatWatch.notificationId(tileIndex)
            )
        }
    }

    /** Posts one notification when the abnormal reset count of the `RESET` line rose since the previous `STATUS` read. */
    private fun checkResetNotification(status: StatusReply) {
        val message = resetWatch.update(status.reset) ?: return
        crashReadPending = true
        postVentilationNotification(
            title = "RLCD Alarm",
            message = message,
            notificationId = ResetWatch.NOTIFICATION_ID
        )
    }

    /** Posts one notification for each frozen reading bit of `LATCH` that rose since the previous `STATUS` read. */
    private fun checkStuckNotifications(status: StatusReply) {
        for (tileIndex in stuckWatch.update(status.latch?.stuck)) {
            postVentilationNotification(
                title = "RLCD Alarm",
                message = StuckWatch.message(panelConfig.tileName(tileIndex)),
                notificationId = StuckWatch.notificationId(tileIndex)
            )
        }
    }

    /** Opens the calibration screen and sends `SPREAD` after a tap on a drift notification. */
    private fun handleCalibrationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_CALIBRATION, false) != true) return
        intent.removeExtra(EXTRA_OPEN_CALIBRATION)
        showHealth = false
        showCalib = true
        withConsolePermission { readSpread() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCalibrationIntent(intent)
    }

    private fun postVentilationNotification(title: String, message: String, notificationId: Int, openCalibration: Boolean = false): Boolean {
        if (NotificationPolicy.shouldSuppressNotification(this, panelConfig)) return false
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val openApp = PendingIntent.getActivity(
            this,
            notificationId,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { if (openCalibration) putExtra(EXTRA_OPEN_CALIBRATION, true) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(openApp)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
        return true
    }

    companion object {
        const val CHANNEL_ID = "rlcd_ventilation_channel"
        const val MAX_RESTORED_VENTILATION_MS = 6 * 60 * 60 * 1000L
        const val NOTIFICATION_ID_WALL_BASE = 2000
        const val EXTRA_OPEN_CALIBRATION = "open_calibration"
    }
}

/** Console commands that a tap on a button sends. */
private const val CONSOLE_STATUS = "STATUS"
private const val CONSOLE_VERSION = "VERSION"
private const val CONSOLE_CRASH = CrashReply.COMMAND
private const val CONSOLE_SELFTEST = "SELFTEST"
private const val CONSOLE_RECEPTION = ReceptionReply.COMMAND
private const val CONSOLE_TIME = "TIME"
private const val CONSOLE_RTC_TRIM = RtcTrimReply.COMMAND
private const val CONSOLE_TIME_SET = "TIME SET"
private const val CONSOLE_CONFIG = "CONFIG"

/** Reads at most [limit] bytes, so a huge picked file never fills the memory. */
private fun java.io.InputStream.readCapped(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
