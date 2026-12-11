# Roadmap

This file lists open work for `rlcd-panel`, the standalone Arduino CLI firmware for the **Waveshare ESP32-S3-RLCD-4.2** development board, and its companion apps (`macos/RlcdCompanion` for macOS, `wearos/RlcdWatch` for Wear OS / Galaxy Watch Ultra 2 and `android/RlcdPhone` for Android smartphones).
The system renders climate telemetry from onboard sensors and external SwitchBot thermo-hygrometers onto a 4.2-inch reflective LCD and broadcasts BLE telemetry to the companion apps.
The list uses priorities. Priority 1 is the highest priority.
Do the work in priority order, unless the maintainer gives a different order.

## Rules for this file

- Write in ASD-STE100 Simplified Technical English.
- Include work across all system targets: the panel firmware (`rlcd_panel/`), the macOS companion app (`macos/RlcdCompanion/`), the Wear OS companion app (`wearos/RlcdWatch/`), and the Android phone companion app (`android/RlcdPhone/`). Do not restrict roadmap planning to the panel firmware alone.
- Add one entry for each open item. Do not give an entry a status. Each entry in this file is open.
- Remove an entry in the pull request that completes it. Describe finished work in `FEATURES.md`.
- Each entry names the code location, the goal, and the acceptance test.
- Each entry has an `Area` line with its tags. Write each tag in lowercase, and use a hyphen inside a tag, for example `tech-debt`. Separate the tags with a comma. Give each entry 2 to 4 tags. Write this line also for each new entry that you add or generate.
- Use a tag that another entry in this file already uses. Add a new tag only for a subject that no tag covers. The Roadmap panel reads this line and filters the list by tag.
- Each entry has a `Rank` line with the model, the total score, the four single scores, and the effort size. See "Rules for ranking".
- Put each entry in the priority that matches its total score. Order the entries inside a priority by total score, highest first. For equal scores, put the smaller effort first. Put a dependency above the entry that needs it.
- Priority 1 holds the most critical user-facing enhancements and core hardware integrations.
- Do not record review findings in this file. Name them in the review report and in the pull request description.

## Priority 1: (Score 34–40)

- [ ] State checkpoint file on the MicroSD card
  Area: feature, firmware, persistence
  Location: rlcd_panel/power_manager.h (`PersistentState`, `PowerManager::SERIALIZED_SIZE`), rlcd_panel/sd_logger.h, rlcd_panel/rlcd_panel.ino (`logToSdCard`), rlcd_panel/serial_console.h (`SerialStatusSnapshot`), tests/test_firmware_logic.cpp, tests/fixtures/status_reply_sample.txt
  Goal: The firmware now runs `loop()` without deep sleep. A power cut loses the full `PersistentState` (histories, latches, event ring, reception history), because only a timer or `KEY` wakeup keeps it. Write the serialized state with its checksum to `/sdcard/state_v1.bin` through `state.tmp` and a rename at each hourly write. Write no file when the serialization fails. Add the `STATUS` line `CHECKPOINT ok=<0|1|--> age_s=<N|--> bytes=<N>` after `FRAME`.
  Test: Add host tests for the file name, the temporary file and rename order, a failed write (old file stays), the `STATUS` line before the first write and after a write, and a `STATE_VERSION` byte in the file header. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 37/40 (Use 9, Setup 8, Harmony 10, Safety 10, Effort M)

- [ ] Restore of the state checkpoint after a power-on
  Area: feature, firmware, persistence
  Location: rlcd_panel/power_manager.h (`PersistentState`, `stateSurvives`), rlcd_panel/rlcd_panel.ino (`restoreHistoriesFromCard`), rlcd_panel/sd_logger.h, tests/test_firmware_logic.cpp
  Goal: This entry needs the state checkpoint file. After a power-on, read `state_v1.bin` before `restoreHistoriesFromCard`. Use it only when the checksum and `STATE_VERSION` match and the RTC time is valid. Shift each `nowMs()` stamp by the RTC time that passed since the write, or clear the stamp when the gap is above 24 hours. A software reset (`REBOOT`) also uses the file. Use the CSV restore as before when the file is missing or rejected. Record `EventCode::STATE_RESTORE` with the result in the detail.
  Test: Add host tests for a good file, a bad checksum, an old `STATE_VERSION`, an invalid RTC time, a gap of 2 hours (stamps shift) and a gap of 30 hours (stamps clear), and the fallback to the CSV restore. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 36/40 (Use 9, Setup 8, Harmony 9, Safety 10, Effort M)

- [ ] Task watchdog for the continuous main loop
  Area: feature, firmware, diagnostics
  Location: rlcd_panel/rlcd_panel.ino (`setup`, `loop`, `runPeriodicCycle`), rlcd_panel/power_manager.h, tests/test_firmware_logic.cpp
  Goal: The loop runs without a stop now. A hung BLE stack, I²C bus or SD card stops the panel until a power cycle. Subscribe the loop task to the ESP-IDF task watchdog with a timeout of 60 s. Reset the watchdog in each `loop()` pass and between the long steps of `runPeriodicCycle` (scan, noise window, `SCAN`, `SELFTEST`, `NTP SYNC`). Put the timeout and the feed points in a host-testable `LoopWatchdog` helper. A watchdog reset shows `RESET reason=TASK_WDT` and counts as abnormal.
  Test: Add host tests for the timeout constant, a feed in each long step and a step that is longer than the timeout. Run the host unit tests and `arduino-cli compile rlcd_panel`. Check on hardware that `NTP SYNC` and `SELFTEST` do not trigger the watchdog.
  Rank: Score 35/40 (Use 7, Setup 9, Harmony 9, Safety 10, Effort M)

- [ ] Clock wrap safety for a long USB run
  Area: firmware, tests, tech-debt
  Location: rlcd_panel/rlcd_panel.ino (`nowMs`), rlcd_panel/power_manager.h (`scanDue`, `consoleListenGrace`), rlcd_panel/sparkline.h (`sampleDue`), rlcd_panel/switchbot_ble.h (`isStale`, `JumpGuard`), rlcd_panel/window_latch.h, rlcd_panel/audio_alert.h (`Snooze`), tests/test_firmware_logic.cpp
  Goal: `nowMs()` wraps after 49.7 days. Before the USB-only change a deep sleep cycle never ran this long, but a continuous run reaches the wrap. Check each time comparison for the unsigned difference rule. Add one host test for each time gate across the wrap. Fix each gate that fails.
  Test: Add host tests with `now_ms` values just before and just after `0xFFFFFFFF` for the scan gate, the hourly sample gate, the stale timeout, the jump guard age, the window latch, the snooze end and the chime reminder. Each test fails without a fix of its gate. Run the host unit tests.
  Rank: Score 34/40 (Use 7, Setup 8, Harmony 9, Safety 10, Effort S)

- [ ] Console command CRASH with the core dump summary
  Area: feature, firmware, console, diagnostics
  Location: rlcd_panel/serial_console.h (`SerialCommandKind`, `SerialConsoleRunner`, `SerialCommandRules`), rlcd_panel/rlcd_panel.ino, rlcd_panel/power_manager.h (`ResetReasonCodec`), tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt, tests/fixtures/crash_reply_sample.txt
  Goal: `STATUS` shows the count of abnormal resets, but not the cause. The partition table `app3M_fat9M_16MB` has a `coredump` partition, and the core writes a dump on a panic. Add `CRASH`. Read the summary with `esp_core_dump_get_summary`. Reply `CRASH task=<name> pc=<8 hex digits> cause=<N> bt=<hex list>` and the `CRC32` line, or `CRASH NONE` and the `CRC32` line without a dump. Add `CRASH CLEAR`, which erases the dump with `esp_core_dump_image_erase` and replies `OK CRASH CLEAR`. Format the reply in a host-testable function. Add `SerialCommandRules` rows: `CRASH` with `ble` 1, `write` 0, `card` 0, and `CRASH CLEAR` with `ble` 2, `write` 1, `card` 0.
  Test: Add host tests for a full summary, an empty backtrace, the backtrace limit, `CRASH NONE`, extra text (`ERR BAD_ARG`), `CRASH CLEAR` on BLE with `ble_console` 1 (`ERR READ_ONLY`) and the two `HELP` rows. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 9, Safety 10, Effort M)

## Priority 2: (Score 28–33)

- [ ] Config key scan_interval_s for the continuous loop
  Area: feature, firmware, config
  Location: rlcd_panel/device_config.h (`DeviceConfigParser::KEYS`, `KEY_COUNT`), rlcd_panel/power_manager.h (`PowerManager::powerConfig`, `PowerConfig::USB_SLEEP_INTERVAL_S`), docs/config.example.ini, macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift, tests/test_firmware_logic.cpp
  Goal: The loop scans each 10 s (`USB_SLEEP_INTERVAL_S`). The user cannot change this interval, and `wake_interval_s` has no effect on USB power. Add the key `scan_interval_s` (10 to 300 s, default 10; 2 bytes at the end of the config trailer). Use it in `PowerManager::powerConfig` on USB power. Use the larger of the key and `wake_interval_s` in `staleTimeoutMs()`. Add the key to the template and to the macOS `ConfigSchema`.
  Test: Add host tests for the range, the default, the trailer byte order, the RTC restore of a bad value and `powerConfig` with 10 and 120 s. Run the host unit tests, `testConfigExampleTemplateInSync`, `swift test` in `macos/RlcdCompanion` and `arduino-cli compile rlcd_panel`.
  Rank: Score 33/40 (Use 6, Setup 9, Harmony 8, Safety 10, Effort S)

- [ ] Loop cycle line in STATUS
  Area: feature, firmware, console, diagnostics
  Location: rlcd_panel/serial_console.h (`SerialStatusSnapshot`), rlcd_panel/battery_monitor.h (`AwakeTimeStats`), rlcd_panel/rlcd_panel.ino (`runPeriodicCycle`), tests/test_firmware_logic.cpp, tests/fixtures/status_reply_sample.txt
  Goal: The `WAKE` and `AWAKE` lines describe deep sleep wake cycles. On the USB-only firmware `cause` is always `POWER_ON`, and `AwakeTimeStats` gets no sample. Measure the duration of each `runPeriodicCycle` call. Add the line `LOOP cycles=<N> last_ms=<N|--> avg_ms=<N|--> max_ms=<N|--> interval_s=<N> uptime_s=<N>` after `WAKE`. Use the 64-bit clock for `uptime_s`. Keep the old lines for the app parsers.
  Test: Add host tests for the line before the first cycle, after one cycle, the running mean over 24 cycles, a saturated duration and an uptime above 49.7 days. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 32/40 (Use 4, Setup 9, Harmony 9, Safety 10, Effort S)

- [ ] Crash summary in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/DiagnosticsReport.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/CrashReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/CrashReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt, scripts/check-protocol-sync.sh, tests/fixtures/crash_reply_sample.txt
  Goal: This entry needs the console command `CRASH`. Send `CRASH` after a `ResetWatch` notice and on a user action. Parse the reply with `CrashReply`. Show the task, the program counter and the backtrace in the diagnostics view and in the sensor health screens. Add the reply to the diagnostics report. Show a `Clear crash record` action with a confirmation, which sends `CRASH CLEAR`. Add `CrashReply.kt` to the shared files of `scripts/check-protocol-sync.sh`.
  Test: Add unit tests in the three apps that read `tests/fixtures/crash_reply_sample.txt` and test `CRASH NONE`, a bad hex value, a missing `CRC32` line and an `ERR` reply. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone` and `wearos/RlcdWatch`, and `scripts/check-protocol-sync.sh`.
  Rank: Score 32/40 (Use 4, Setup 9, Harmony 9, Safety 10, Effort M)

- [ ] Telemetry advertising between the scans
  Area: feature, firmware, wearos, android
  Location: rlcd_panel/rlcd_panel.ino (`broadcastTelemetry`, `loop`), rlcd_panel/ble_telemetry.h (`BleTelemetryCodec::advertiseMs`), rlcd_panel/power_manager.h (`consoleListenGrace`), tests/test_firmware_logic.cpp
  Goal: The panel advertises the telemetry frame for 2000 ms in each cycle of 10 s. A phone or watch scan that starts in the other 8 s finds no frame. On USB power, keep the advertising on between the scans while no BLE console central is connected. Stop it before each scan and before a BLE console start. Keep the frame content and the sequence rules.
  Test: Add host tests for the start and stop decision: no central, a connected central, a scan due, `ble_broadcast_enabled=0`. Run the host unit tests and `arduino-cli compile rlcd_panel`. Check on hardware that the Wear OS app gets a frame within 3 s of a scan start.
  Rank: Score 31/40 (Use 8, Setup 4, Harmony 9, Safety 10, Effort M)

- [ ] Event code for a low heap minimum
  Area: feature, firmware, diagnostics
  Location: rlcd_panel/sd_logger.h (`EventCode`, `EventRing::MAX_CODE`), rlcd_panel/rlcd_panel.ino (`runPeriodicCycle`), rlcd_panel/power_manager.h (`PersistentState`), tests/test_firmware_logic.cpp
  Goal: A continuous run can leak heap over days. `STATUS` shows the heap only on request. Record `EventCode::HEAP_LOW` 30 once when `ESP.getMaxAllocHeap()` drops below 16384 bytes, and once again when it rises above 24576 bytes. Put the detail as the largest block in KB. Keep the latch bit in `PersistentState`. Use the limit of `MemoryMetrics.lowLargestBytes`.
  Test: Add host tests for the set edge, the hold band, the release edge, a power-on and the RTC restore of a bad latch byte. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 30/40 (Use 3, Setup 8, Harmony 9, Safety 10, Effort S)

- [ ] Config warnings for keys without effect on the USB-only firmware
  Area: feature, firmware, config
  Location: rlcd_panel/device_config.h (`DeviceConfigWarnings::collect`), tools/check_config.cpp, docs/config.example.ini, tests/test_firmware_logic.cpp, tests/test_scripts.sh
  Goal: The keys `wake_interval_s`, `night_wake_interval_s` and `battery_offset_mv` have no effect after the removal of the deep sleep and the panel battery checks. A user who changes them sees no result. Add the warning `NO_EFFECT` for each of these keys with a value that differs from the default. Mark the three keys in the template comments.
  Test: Add host tests for each key with the default (no warning) and with another value (one `WARN` line). `scripts/check-config.sh` prints the line and keeps exit code 0. Run the host unit tests and `tests/test_scripts.sh`.
  Rank: Score 30/40 (Use 3, Setup 9, Harmony 8, Safety 10, Effort S)

- [ ] Sectioned PersistentState layout with a version for each section
  Area: tech-debt, firmware, persistence
  Location: rlcd_panel/power_manager.h (`PersistentState`, `PowerManager::serialize`, `PowerManager::restore`, `STATE_VERSION`), rlcd_panel/*_latch.h, tests/test_firmware_logic.cpp, AGENTS.md
  Goal: Each new latch adds bytes just before the checksum and increments `STATE_VERSION` (now 96). A firmware update with a new version rejects the full state, so the histories, the latches and the event ring are lost after each flash. Change the layout to a header and a list of sections. Each section has an ID, a version, a length and its own CRC-8. The restore takes each known section with a known version and a good CRC, and starts each other section empty. Keep one global checksum over the full block. Keep the restore checks of each section. Remove the global `STATE_VERSION` gate.
  Test: Add host tests for a round trip of each section, an unknown section ID (skipped), a new section version (that section empty, the other sections kept), a bad section CRC, a truncated block and a bad global checksum. Add a test that a block of the old layout starts empty. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 29/40 (Use 5, Setup 6, Harmony 9, Safety 9, Effort L)

- [ ] Loop cycle metrics in the three apps
  Area: macos, android, wearos, diagnostics
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/DiagnosticsReport.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt
  Goal: This entry needs the `STATUS` line `LOOP`. Parse it with `LoopMetrics`. Show the uptime, the last and the maximum cycle duration and the scan interval in the diagnostics view and in the sensor health screens. Hide the `AWAKE` and `WAKE` groups when the `LOOP` line exists. Add the line to the diagnostics report.
  Test: Add unit tests in the three apps for a full line, `--` fields, a missing line and a bad number. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone` and `wearos/RlcdWatch`, and `scripts/check-protocol-sync.sh`.
  Rank: Score 29/40 (Use 3, Setup 8, Harmony 8, Safety 10, Effort M)

- [ ] Calibration due line in the macOS and Android widgets
  Area: feature, macos, android
  Location: macos/RlcdCompanion/Sources/RlcdWidget/RlcdWidget.swift, macos/RlcdCompanion/Sources/RlcdProtocol/WidgetSnapshot.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/ClimateWidgetModel.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/WidgetSnapshotStore.kt
  Goal: The Wear OS tile shows a calibration due line, but the desktop and home screen widgets do not. Store the oldest due sensor and its age from the last `CALIB AGE` reply in the widget snapshot. Show `Calibrate: <name>` in both widgets when the age is above `calib_max_age_d`. Use the rules of the Wear OS tile for a missing reply and for limit 0.
  Test: Add unit tests for a due sensor, no due sensor, limit 0, an old snapshot without the field and the snapshot round trip. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 29/40 (Use 5, Setup 7, Harmony 7, Safety 10, Effort M)

- [ ] Hide the panel cell battery in the three apps for an unknown cell
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdCompanion/Views.swift, macos/RlcdCompanion/Sources/RlcdWidget/RlcdWidget.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/PhoneDashboardScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/ClimateWidgetModel.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/WatchDashboardScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/tile/ClimateTileModel.kt
  Goal: The USB-only firmware sends the cell percentage 255 (`CELL_UNKNOWN`) in each frame. The apps show `--` in the cell field, which looks like a fault. Hide the cell field and the cell chart when each frame of the last 24 hours has 255. Show the field again on the first known value.
  Test: Add unit tests in the three apps for frames with 255 only, a mixed series and a known value. Run `swift test` in `macos/RlcdCompanion` and `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch`.
  Rank: Score 28/40 (Use 6, Setup 3, Harmony 9, Safety 10, Effort S)

## Priority 3: (Score 22–27)

- [ ] Low heap warning in the Android and Wear OS sensor health screens
  Area: feature, android, wearos, diagnostics
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt
  Goal: The macOS app shows a warning when the `largest=` value of the `MEMORY` line is below 16384 bytes (`MemoryMetrics.lowLargestBytes`). The Android and Wear OS screens show the values without a warning. Add `MemoryState.LOW_LARGEST_BYTES` with the same limit to the shared `StatusReply.kt`. Put the `⚠` mark before the heap text below the limit.
  Test: Add tests in both apps for 16383, 16384 and a missing line. Run `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch` and `scripts/check-protocol-sync.sh`.
  Rank: Score 26/40 (Use 2, Setup 7, Harmony 7, Safety 10, Effort S)

- [ ] Event code for a slow loop cycle
  Area: feature, firmware, diagnostics
  Location: rlcd_panel/sd_logger.h (`EventCode`, `EventRing::MAX_CODE`), rlcd_panel/rlcd_panel.ino (`runPeriodicCycle`), tests/test_firmware_logic.cpp
  Goal: A slow SD card or a long BLE scan can delay the next cycle without a reset. Record `EventCode::CYCLE_SLOW` once when a cycle takes more than 30 s. Put the duration in seconds in the detail, saturated at 65535. Do not record a cycle that runs `SELFTEST`, `NTP SYNC` or the microphone calibration.
  Test: Add host tests for 29 s, 31 s, a saturated value and an excluded cycle. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 26/40 (Use 2, Setup 7, Harmony 7, Safety 10, Effort S)

- [ ] Contract check of the STATUS lines in the three apps
  Area: tests, console, macos, android
  Location: scripts/check-status-contract.sh, tests/fixtures/status_reply_sample.txt, tests/fixtures/status_contract.txt, macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt, tests/test_scripts.sh, .github/workflows/ci.yml
  Goal: The firmware adds `STATUS` lines often, and each app parses a different subset. No check shows which line an app parses and which line it ignores by intent. Add `tests/fixtures/status_contract.txt` with one row for each line prefix of the `STATUS` sample: `<prefix>,<macos>,<android>,<wearos>` with `parse` or `ignore`. Add `scripts/check-status-contract.sh`. It fails for a prefix in the sample without a row, a row without a prefix in the sample, and a `parse` row whose prefix string the app source does not contain. Add `--self-test`. Run it in the CI job `Host tests`.
  Test: `tests/test_scripts.sh` runs the self-test and the check on the real files. A new line in a copy of the sample without a row gives exit 1. Run `tests/test_scripts.sh`.
  Rank: Score 26/40 (Use 1, Setup 6, Harmony 9, Safety 10, Effort S)

- [ ] Scan interval in the Android and Wear OS config editors
  Area: feature, android, wearos, config
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ConfigSchema.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/PanelConfig.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ConfigSchema.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/PanelConfig.kt, scripts/check-protocol-sync.sh
  Goal: This entry needs the config key `scan_interval_s`. Add the key to both `ConfigSchema` files with the range, the default and the unit. Show it in the Android config editor and in the Wear OS changed settings list.
  Test: Extend the schema tests of both apps against `docs/config.example.ini`. Run `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch` and `scripts/check-protocol-sync.sh`.
  Rank: Score 26/40 (Use 3, Setup 8, Harmony 5, Safety 10, Effort M)

- [ ] CRC32 check of the console reply fixtures
  Area: tests, tech-debt, console
  Location: tests/test_scripts.sh, scripts/check-fixtures.sh, tests/fixtures/, .github/workflows/ci.yml
  Goal: The three app suites read the reply samples in `tests/fixtures/`, but no check proves that the `CRC32` line of each sample matches its bytes. A hand edit of a sample can make the apps accept a reply that the firmware never sends. Add `scripts/check-fixtures.sh`. Calculate the CRC-32 (IEEE) of the bytes after the first line up to the `CRC32` line of each `*_reply*_sample.txt` file. Print `BAD <file>` for each mismatch and exit 1. Add `--self-test` with a good and a bad sample. Run it in the CI job `Host tests`.
  Test: `tests/test_scripts.sh` runs the self-test and the check on the real fixtures. A changed byte in a copy of a sample gives exit 1. Run `tests/test_scripts.sh`.
  Rank: Score 25/40 (Use 1, Setup 5, Harmony 9, Safety 10, Effort S)

- [ ] Lost sensor marker in the macOS and Android widgets
  Area: feature, macos, android
  Location: macos/RlcdCompanion/Sources/RlcdWidget/RlcdWidget.swift, macos/RlcdCompanion/Sources/RlcdProtocol/WidgetSnapshot.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/ClimateWidgetModel.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/ClimateWidgetReceiver.kt
  Goal: A room without a valid tile in the telemetry frame shows `--` in the widgets. The user cannot tell a lost sensor from a missing frame. Show `LOST` for a room whose tile bit is clear in a fresh frame. Keep `--` for a stale frame.
  Test: Add unit tests for a fresh frame with a clear bit, a stale frame and a set bit. Run `swift test` in `macos/RlcdCompanion` and `gradle testDebugUnitTest` in `android/RlcdPhone`.
  Rank: Score 25/40 (Use 6, Setup 3, Harmony 6, Safety 10, Effort M)

- [ ] Remove the deep sleep and panel battery code paths
  Area: tech-debt, firmware, tests
  Location: rlcd_panel/power_manager.h (`WakeupCause`, `stateSurvives`, `needsConfigLoad`, `PowerConfig`), rlcd_panel/battery_monitor.h (`BatteryHistory`, `AwakeTimeStats`, `CycleTracker`), rlcd_panel/rlcd_panel.ino, rlcd_panel/dashboard_view.h, tests/test_firmware_logic.cpp, AGENTS.md
  Goal: The firmware runs on USB power only, but the wake cycle state machine, the battery runtime estimator, the charge cycle counter and the empty battery screen remain. They use RTC bytes and test code, and they make the `STATUS` lines misleading. Remove the dead paths in several small pull requests. Keep each console reply line that an app parses, with `--` values. Update `AGENTS.md` in each pull request.
  Test: The host test count drops only by the tests of removed code. Each pull request keeps the host unit tests, `arduino-cli compile rlcd_panel`, the DRAM check of `scripts/flash-firmware.sh` and the app suites green.
  Rank: Score 25/40 (Use 1, Setup 5, Harmony 9, Safety 10, Effort L)

- [ ] Split serial_console.h into command family headers
  Area: tech-debt, firmware, console
  Location: rlcd_panel/serial_console.h, rlcd_panel/console/ (new), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, AGENTS.md
  Goal: `serial_console.h` has more than 5,200 lines with the parser, the rules table, the runner and each command reply. Each new command changes this file. Move the code into headers for each command family under `rlcd_panel/console/`: `parser.h`, `rules.h`, `status.h`, `config.h`, `slot.h`, `calib.h`, `logs.h`, `diagnostics.h`. Keep `serial_console.h` as the one include that the sketch and the tests use. Keep `SerialConsoleBuffers` in one header, because the DRAM limit needs one copy. Do not change a reply byte. Do this work in several pull requests, one family for each pull request.
  Test: The host test count does not change. Each moved header compiles alone with `-Wall -Wextra -Werror`. The DRAM check of `scripts/flash-firmware.sh` gives the same free DRAM or more. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 25/40 (Use 1, Setup 5, Harmony 9, Safety 10, Effort L)

- [ ] Remove the battery runtime preview from the macOS and Android config editors
  Area: tech-debt, macos, android
  Location: macos/RlcdCompanion/Sources/RlcdCompanion/ConfigEditorView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/
  Goal: The config editors show a battery runtime preview for `wake_interval_s`. The panel has no battery operation now, so the preview gives a false figure. Remove the preview and its tests. Keep the key in the editor.
  Test: Remove the preview tests. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 24/40 (Use 2, Setup 5, Harmony 7, Safety 10, Effort S)

- [ ] Checkpoint state in the three app diagnostics
  Area: macos, android, wearos, diagnostics
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt
  Goal: This entry needs the `STATUS` line `CHECKPOINT`. Parse it in the three apps. Show the age of the last checkpoint. Show a warning when `ok=0` or the age is above 2 hours.
  Test: Add unit tests in the three apps for a good line, `ok=0`, an age of 3 hours, `--` fields and a missing line. Run `swift test` in `macos/RlcdCompanion`, `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch`, and `scripts/check-protocol-sync.sh`.
  Rank: Score 24/40 (Use 2, Setup 7, Harmony 5, Safety 10, Effort M)

- [ ] Shared Kotlin protocol module for the phone and the watch
  Area: tech-debt, android, wearos
  Location: shared/protocol/ (new Gradle module), android/RlcdPhone/settings.gradle.kts, android/RlcdPhone/app/build.gradle.kts, wearos/RlcdWatch/settings.gradle.kts, wearos/RlcdWatch/app/build.gradle.kts, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/, scripts/check-protocol-sync.sh, .github/workflows/ci.yml
  Goal: 71 protocol files are equal copies in the phone and the watch app, except the `package` line. `scripts/check-protocol-sync.sh` finds a difference, but each change must still be written two times. Move the shared files into one Kotlin JVM module `shared/protocol` with the package `com.rlcdpanel.protocol`. Include it in both builds with `includeBuild` or a source set. Move the shared tests with the files. Keep each app-specific file in its app. Remove `check-protocol-sync.sh` when no copy remains, or reduce it to the remaining pairs. Do this work in several pull requests.
  Test: The sum of the unit tests of both apps does not drop. Run `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone` and `wearos/RlcdWatch`, and the CI jobs of both apps.
  Rank: Score 24/40 (Use 1, Setup 4, Harmony 9, Safety 10, Effort L)

- [ ] Config key display_cycle_s to rotate the views
  Area: feature, firmware, display, config
  Location: rlcd_panel/device_config.h (`DeviceConfigParser::KEYS`, `KEY_COUNT`), rlcd_panel/button_handler.h (`DisplayModeController`), rlcd_panel/rlcd_panel.ino (`loop`), docs/config.example.ini, macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift, tests/test_firmware_logic.cpp
  Goal: The continuous loop can change the view without a `KEY` press. Add the key `display_cycle_s` (0 is off, else 30 to 600 s, default 0). Show the dashboard and the stats view in turn at this interval. Skip the spectrum view, because it needs the microphone. A `KEY` press stops the rotation until the next power-on.
  Test: Add host tests for the range, the default, the rotation order, the skip of the spectrum view and the stop after a press. Run the host unit tests, `testConfigExampleTemplateInSync`, `swift test` in `macos/RlcdCompanion` and `arduino-cli compile rlcd_panel`.
  Rank: Score 23/40 (Use 6, Setup 2, Harmony 5, Safety 10, Effort M)

- [ ] Shared TileLatch base and latch registry
  Area: tech-debt, firmware, persistence, display
  Location: rlcd_panel/dry_latch.h, rlcd_panel/heat_latch.h, rlcd_panel/wall_latch.h, rlcd_panel/window_latch.h, rlcd_panel/stuck_latch.h, rlcd_panel/drift_latch.h, rlcd_panel/calib_due.h, rlcd_panel/ventilate_latch.h, rlcd_panel/power_manager.h (`resetSlot`, `swapSlotsByUser`), rlcd_panel/dashboard_view.h, tests/test_firmware_logic.cpp
  Goal: Eight latches repeat the same rules: a tile mask with bit 0 onboard and bits 1 to 10 slots, a restore check for a bit above bit 10 or of an empty slot, a clear in `resetSlot`, a swap in `swapSlotsByUser`, one event for each changed bit and one badge letter. Each new latch edits each of these places. Add a `TileLatchMask` type with these common operations and one table of the latches with the badge letter, the event code and the badge order. Make `resetSlot`, `swapSlotsByUser`, the event loop and the badge draw read the table. Keep the set and release rules in each latch. Keep the RTC bytes and the badge pixels equal.
  Test: The host test count does not drop. Add host tests for the common operations and for the table order. The preview images of `scripts/generate-display-preview.sh` do not change. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 23/40 (Use 1, Setup 4, Harmony 9, Safety 9, Effort M)

- [ ] Describe the USB-only loop in AGENTS.md and README.md
  Area: docs, tech-debt, firmware
  Location: AGENTS.md, README.md
  Goal: `AGENTS.md` invariant 7 and many module lines still describe the deep sleep cycle, `loop()` that never runs and the battery wake intervals. A new contributor reads wrong rules. Rewrite invariant 7 for the continuous `loop()`, the 10 s scan gate and `consoleListenGrace`. Mark the battery and wake cycle lines as inactive.
  Test: `rg -n 'esp_deep_sleep_start' AGENTS.md README.md` finds no rule that the code breaks. Run the host unit tests to confirm that no test reads the changed text.
  Rank: Score 22/40 (Use 0, Setup 5, Harmony 7, Safety 10, Effort S)

- [ ] Move the module details from AGENTS.md to FEATURES.md
  Area: docs, tech-debt
  Location: AGENTS.md, FEATURES.md
  Goal: This entry needs the entry that describes the USB-only loop. `AGENTS.md` has about 139 KB. Most lines record each reply field, each RTC byte and each old `STATE_VERSION` value, and some values are out of date (for example `KEY_COUNT 57`). An agent reads this file in each session. Keep one line for each module with its purpose, the invariants and the verification commands. Move the details to the matching `FEATURES.md` section. Remove version numbers that the code holds (`STATE_VERSION`, `KEY_COUNT`).
  Test: `AGENTS.md` is below 20 KB. Each header in `rlcd_panel/` has one line in `AGENTS.md`. `rg -n 'STATE_VERSION\` is [0-9]' AGENTS.md` finds no match. Run the host unit tests to confirm that no test reads the changed text.
  Rank: Score 22/40 (Use 0, Setup 5, Harmony 7, Safety 10, Effort S)

- [ ] Split dashboard_view.h into view renderers
  Area: tech-debt, firmware, display
  Location: rlcd_panel/dashboard_view.h, rlcd_panel/view/ (new), tools/render_display_preview.cpp, tests/test_firmware_logic.cpp
  Goal: `dashboard_view.h` has more than 2,400 lines and includes 25 headers, also the BLE, audio and NTP modules. Each view change compiles each module. Move the tile, stats, chart, week chart, spectrum and diagnostics renderers into headers under `rlcd_panel/view/`. Give each renderer a small input struct instead of the full `SystemInfo`. Keep `DashboardView::render` as the entry point.
  Test: The preview images of `scripts/generate-display-preview.sh` are bit-identical before and after the move. Each view header includes only the modules that it reads. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 22/40 (Use 0, Setup 4, Harmony 8, Safety 10, Effort M)

- [ ] Move the globals of rlcd_panel.ino into service modules
  Area: tech-debt, firmware
  Location: rlcd_panel/rlcd_panel.ino, rlcd_panel/app_services.h (new), tests/test_firmware_logic.cpp
  Goal: `rlcd_panel.ino` has more than 2,000 lines and 46 `g_*` globals. The sensor read, the BLE scan, the console service, the SD log and the render share these globals without a clear owner. Group them into services with one owner each: `SensorService`, `BleService`, `ConsoleService`, `LogService`, `DisplayService`. Give each service an explicit interface. Make the decision code of each service host-testable with fakes. Keep the order of the steps in `runPeriodicCycle`.
  Test: Add host tests for the decision code of each service with fakes. The behaviour on hardware does not change: `STATUS`, `SELFTEST` and one hourly write give the same replies and files. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 22/40 (Use 0, Setup 5, Harmony 8, Safety 9, Effort M)

- [ ] Split AppModel.swift of the macOS app into feature stores
  Area: tech-debt, macos
  Location: macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, macos/RlcdCompanion/Sources/RlcdCompanion/Stores/ (new), macos/RlcdCompanion/Sources/RlcdCompanion/*View.swift
  Goal: `AppModel.swift` holds the link, the command queue and the state of each feature (config, calibration, scan, archive, alerts, diagnostics) in one class. Move the feature state into stores (`ConfigStore`, `CalibrationStore`, `ScanStore`, `ArchiveStore`, `DiagnosticsStore`). Keep one `ConsoleLink` for the transport and the command queue. Each view reads only its store.
  Test: The macOS test count does not drop. Add tests for one store with a fake `ConsoleLink`. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 22/40 (Use 0, Setup 4, Harmony 8, Safety 10, Effort M)

- [ ] Split the host test suite into topic files
  Area: tests, tech-debt, firmware
  Location: tests/test_firmware_logic.cpp, tests/firmware/, .github/workflows/ci.yml, AGENTS.md
  Goal: `tests/test_firmware_logic.cpp` has more than 34,000 lines in one translation unit. A full build of the file is slow, and a failure is hard to find. Move the tests into topic files (for example BLE, console, config, latches, logger, display) under `tests/firmware/`. Keep one `main` that runs each topic. Keep the compile command of `AGENTS.md` valid, or update `AGENTS.md` and `ci.yml` in the same pull request. Do not change a test.
  Test: The test count before and after the move is equal. Each topic file compiles with `-Wall -Wextra -Werror`. Run the host unit tests and the CI job `Host tests`.
  Rank: Score 22/40 (Use 0, Setup 4, Harmony 8, Safety 10, Effort L)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
