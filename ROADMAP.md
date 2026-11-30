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

## Priority 1: Sensor Setup and Calibration (Score 34–40)

- [x] Clear the calibration date of a slot in SLOT REPLACE
  Location: rlcd_panel/serial_console.h (`SerialConsoleRunner::replaceSlot`, `CalibrationStamper`), rlcd_panel/power_manager.h (`CalibDateStore`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp
  Goal: `SLOT REPLACE` writes the default offsets and the default gain of a new sensor, but the NVS key `cal_d<N>` keeps the date of the old sensor. `CALIB AGE`, `SELFTEST` and the `CAL <N>D` line then show a wrong age. Remove the key `cal_d<N>` after a successful file write, so the slot shows an unknown date. A failed write keeps the key. Add `bool clear(uint8_t sensor)` to `CalibDateStore` and to the fake store of the host tests.
  Test: Add host tests with the fake store: a successful replace clears only the date of slot N, `ERR DUPLICATE_MAC`, `ERR NO_CARD` and `ERR WRITE_FAILED` keep the date, and the next `CALIB AGE` reply has an empty `date` field for slot N. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 6, Setup 10, Harmony 8, Safety 10, Effort S)

## Priority 2: Configuration and Control (Score 28–33)

- [x] Event text for CONFIG_RESTORE in the three apps
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/EventText.swift, macos/RlcdCompanion/Sources/RlcdProtocol/EventFilter.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/EventText.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/EventFilter.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/EventText.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/EventFilter.kt, tests/fixtures/events_reply_sample.txt
  Goal: The firmware records `EventCode::CONFIG_RESTORE` 29, but the three event logs show the raw text. Show `Config restored (<USB|BLE>)` from the high byte of the detail. Put the code in the `config` filter category with `CONFIG_SET`. Add one `CONFIG_RESTORE` row to the shared events fixture. Keep the Kotlin copies equal except the `package` line.
  Test: Add `EventText` tests in the three apps for detail `0x0000`, `0x0100` and an unknown transport byte (raw text). Run `swift test` in `macos/RlcdCompanion`, `gradle testDebugUnitTest` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 32/40 (Use 4, Setup 8, Harmony 10, Safety 10, Effort S)

- [x] Console command CONFIG BACKUP with the keys that an undo changes
  Area: feature, firmware, console, config
  Location: rlcd_panel/serial_console.h (`SerialCommandKind`, `SerialCommandRules`, `SerialConsoleRunner`), rlcd_panel/device_config.h (`DeviceConfigParser`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt, tests/fixtures/config_backup_reply_sample.txt
  Goal: The user cannot see what `CONFIG RESTORE` will change. Add the console command `CONFIG BACKUP`. Parse `config.bak` and `config.ini` with `DeviceConfigParser`. Send `BEGIN CONFIG BACKUP`, the header `key,current,backup`, one row for each key of `KEYS` with a different value in `KEYS` order, `END CONFIG BACKUP <N>` and the `CRC32` line. Reply `ERR NO_BACKUP`, `ERR NO_CARD` or `ERR READ_FAILED`, and `ERR BAD_ARG` for extra text. The command reads only and mounts the card itself. Add the `SerialCommandRules` row (`ble` 1, `write` 0, `card` 1).
  Test: Add host tests with the fake `Storage`: two changed keys give two rows in `KEYS` order, equal files give `END CONFIG BACKUP 0`, a missing backup gives `ERR NO_BACKUP`, and no file changes. Add the reply fixture and update the `HELP` fixture. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 31/40 (Use 4, Setup 9, Harmony 8, Safety 10, Effort M)

- [ ] Undo preview from CONFIG BACKUP in the macOS and Android apps
  Area: feature, macos, android, config
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Replies.swift (`ConsoleCommand`), macos/RlcdCompanion/Sources/RlcdProtocol/ConfigBackup.swift, macos/RlcdCompanion/Sources/RlcdCompanion/ConfigEditorView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ConfigBackup.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/ConfigBackupScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt
  Goal: Needs "Console command CONFIG BACKUP with the keys that an undo changes". Send `CONFIG BACKUP` before the confirmation of `Undo last change`. Show each key with the current and the backup value in the confirmation. Disable the button for `END CONFIG BACKUP 0` and for `ERR NO_BACKUP`. Keep the old confirmation text when the firmware replies `ERR BAD_ARG` or an unknown command.
  Test: Add parser tests against `tests/fixtures/config_backup_reply_sample.txt`, for zero rows, for a wrong column count and for `ERR NO_BACKUP` in both apps. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 30/40 (Use 4, Setup 8, Harmony 9, Safety 9, Effort M)

- [x] Undo last change on the Wear OS watch
  Area: feature, wearos, config
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/ConfigChangedScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/
  Goal: The macOS and Android apps send `CONFIG RESTORE`, the watch does not. Add an `Undo last change` chip with a confirmation to the changed settings screen. Send `CONFIG RESTORE`, then `CONFIG CHANGED` to refresh the list. Show `No backup` for `ERR NO_BACKUP` and `Needs ble_console=2` for `ERR READ_ONLY`. Hide the chip when `HELP` gives no row for `CONFIG RESTORE`.
  Test: Add unit tests for the command text, the error texts and the hidden chip without a `HELP` row. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 28/40 (Use 4, Setup 8, Harmony 8, Safety 8, Effort S)

- [ ] Calibration date after a CONFIG RESTORE that changes offsets
  Area: bug, firmware, calibration
  Location: rlcd_panel/serial_console.h (`SerialConsoleRunner::restoreConfig`, `CalibrationAge::sensorOfKey`, `CalibrationStamper`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp
  Goal: `CONFIG RESTORE` can put back old offsets and gains, but it stamps no calibration date. Compare the offset and gain keys of the old and the restored text with `CalibrationAge::sensorOfKey`. Stamp the RTC date for each sensor with a changed key through the same `CalibrationStamper` as `SET`. An untrusted RTC time writes nothing. A failed restore writes nothing.
  Test: Add host tests with the fake store: a restore that changes `slot2_temp_offset_c` stamps only sensor 2, a restore that changes only `wake_interval_s` stamps nothing, and a failed write stamps nothing. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 28/40 (Use 3, Setup 8, Harmony 7, Safety 10, Effort S)

## Priority 3: Display and Logging (Score 22–27)

- [x] Seven-day telemetry history in the macOS app
  Area: feature, macos, logging
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/, macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, macos/RlcdCompanion/Sources/RlcdCompanion/ClimateChartView.swift, macos/RlcdCompanion/Tests/RlcdProtocolTests/
  Goal: The Android and Wear OS apps keep seven days of telemetry frames, the macOS app keeps only the `HISTORY` reply. Keep one sample each 15 minutes for each tile from the received telemetry frames in a file in the application support folder. Drop samples older than seven days at each write. Add a `7 days` chart with the temperature and the humidity of one tile. A corrupt file starts an empty history.
  Test: Add `TelemetryHistory` tests with an injected clock for the 15 minute gate, the drop of old samples, a clock that ran back, a corrupt file and the two pages of the frame. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 25/40 (Use 6, Setup 2, Harmony 8, Safety 9, Effort M)

- [ ] Year overview on the Wear OS watch
  Area: feature, wearos, charts
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MoldSummaryScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/
  Goal: The macOS and Android apps show a year overview, the watch shows only the monthly mold summary. Keep each received `DAYS` row with its date in the local store. Add a `Year` page with the monthly minimum and maximum temperature, mold hours and heat hours of the focused room. Show `--` for a month without rows.
  Test: Add unit tests for the month grouping, the gap month, a repeated date (the newer row wins) and `daily_v5` rows with empty heat fields. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 25/40 (Use 5, Setup 2, Harmony 8, Safety 10, Effort M)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
