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
- Each entry has a `Rank` line with the model, the total score, the four single scores, and the effort size. See "Rules for ranking".
- Put each entry in the priority that matches its total score. Order the entries inside a priority by total score, highest first. For equal scores, put the smaller effort first. Put a dependency above the entry that needs it.
- Priority 1 holds the most critical user-facing enhancements and core hardware integrations.
- Do not record review findings in this file. Name them in the review report and in the pull request description.

## Priority 1: Sensor Setup and Calibration (Score 34–40)

- [ ] Calibration age check in the console command SELFTEST
  Location: rlcd_panel/serial_console.h (`SelfTestChecks`, `SerialConsoleRunner::selfTest`), rlcd_panel/power_manager.h (`CalibDateStore`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, tests/fixtures/selftest_reply_sample.txt
  Goal: Add the eighth row `CHECK calib` after `reception`. `SelfTestChecks::calibration(dates, count, today)` reads the 11 `CalibrationAge` dates. Give `OK oldest=<N>d` when each sensor with a reading has a date of 365 days or less. Give `FAIL OLD=<sensor>` for the first sensor with an older date. Give `SKIP NO_TIME` for an untrusted RTC time and `SKIP NO_DATE` when no sensor has a date. Ignore empty slots. Read NVS only. Do not mount the card. Do not change the RTC layout or `STATE_VERSION`.
  Test: Add host tests for each verdict, for a date of exactly 365 days (`OK`) and 366 days (`FAIL`), and for an empty slot with an old date (ignored). Assert that `pass` and `fail` of the `END SELFTEST` line count the new row. Update the fixture and run the macOS, Android and Wear OS `SelfTestReply` tests against it. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 35/40 (Use 6, Setup 10, Harmony 9, Safety 10, Effort S)

- [ ] Calibration age in the Android calibration screen
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/CalibrationScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/CalibrationReply.kt, android/RlcdPhone/app/src/test/java/com/rlcdpanel/phone/protocol/CalibrationAgeReplyTest.kt
  Goal: The Kotlin parser reads `CALIB AGE`, but no Android screen shows the result. Send `CALIB AGE` when the calibration screen opens and after each applied proposal. Show one row for each sensor with `CalibrationAgeRow.text`. Show a warning symbol above 365 days. Show `Not calibrated` for an empty date and `Clock not set` for empty days.
  Test: Add unit tests for the row text of a known date, an empty date, empty days and the 365 and 366 day limits. Read `tests/fixtures/calib_age_reply_sample.txt` in the test. Run `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 35/40 (Use 6, Setup 10, Harmony 9, Safety 10, Effort S)

- [ ] Calibration age on the Wear OS watch
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/CalibrationScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/CalibrationReply.kt, wearos/RlcdWatch/app/src/test/java/com/rlcdpanel/watch/protocol/CalibrationAgeReplyTest.kt
  Goal: Add a `Calibration age` chip to the watch calibration screen. Send `CALIB AGE` over the BLE console on a user action. Show one short row for each sensor (`<name> <N> d`). Mark rows above 365 days. Keep `CalibrationReply.kt` equal to the phone copy except the `package` line.
  Test: Add unit tests for the short row text and the 365 and 366 day limits with the shared fixture. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch` and `./scripts/check-protocol-sync.sh`.
  Rank: Score 34/40 (Use 6, Setup 9, Harmony 9, Safety 10, Effort S)

- [ ] Slot replace on the Wear OS watch
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/ (slot screen), wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/, wearos/RlcdWatch/app/src/test/java/com/rlcdpanel/watch/protocol/
  Goal: The macOS and Android apps send `SLOT REPLACE <N> <MAC>`. The watch can only release and swap slots. Add a `Replace sensor` action to the watch slot screen. `SCAN` gives `ERR NOT_OVER_BLE`. Take the MAC from the `REJECTS` rows of the last scan (`UNASSIGNED`, `FULL` or `WEAK`). Ask for a confirmation. Map `ERR READ_ONLY` to `Set ble_console=2 to apply` and `ERR DUPLICATE_MAC` to a short text.
  Test: Add unit tests for the command text (slot 1 and 10, MAC in uppercase), for the refusal of an all-zero MAC and for each error text. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 34/40 (Use 6, Setup 10, Harmony 9, Safety 9, Effort S)

- [ ] Signal strength statistics in the console command RECEPTION
  Location: rlcd_panel/switchbot_ble.h (`ReceptionHistory`), rlcd_panel/power_manager.h, rlcd_panel/serial_console.h (`SerialConsoleRunner::showReception`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, tests/fixtures/reception_rssi_reply_sample.txt
  Goal: The reception mask shows missed scans but not the signal margin. Store one `int8` RSSI for each counted scan of each slot (24 values for 10 slots, 240 bytes in `PersistentState::reception`). Store 0 for a missed scan. Add the columns `rssi_min,rssi_mean,rssi_max` after `mask` (empty without a received scan). Reject an RSSI above 0 dBm, a value for a missed scan and a value beyond the counted scans in the RTC restore. Increase `STATE_VERSION` to 91. Keep `reception_reply_sample.txt` for the old app parsers.
  Test: Add host tests for the shift of the RSSI ring with the mask, the mean of the received scans only, the empty fields, the RTC round trip and each rejected byte. Add the new fixture. Run the host unit tests, `./scripts/generate-display-preview.sh` and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 6, Setup 10, Harmony 9, Safety 9, Effort M)

## Priority 2: Configuration and Control (Score 28–33)

- [ ] Calibration age warning in the macOS app
  Location: macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/Calibration.swift, macos/RlcdCompanion/Tests/RlcdProtocolTests/CalibrationAgeTests.swift
  Goal: Send `CALIB AGE` with each diagnostics refresh. Post one macOS notification for each sensor with a reading and an age above 365 days. Post it again only after 30 days. Store the last notice date of each sensor in `UserDefaults`. Add a `Calibrate` action that opens `CalibrationView` with the sensor selected.
  Test: Add tests with an injected clock for the first notice, no notice inside 30 days, a new notice after 30 days, no notice for an empty slot and no notice for empty days. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 33/40 (Use 5, Setup 9, Harmony 9, Safety 10, Effort S)

- [ ] Signal strength statistics in the macOS reception strip
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/ReceptionReply.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Tests/RlcdProtocolTests/
  Goal: Needs "Signal strength statistics in the console command RECEPTION". Parse the optional columns `rssi_min`, `rssi_mean` and `rssi_max` (`nil` for an empty field and for the old 6-column header). Show `<min> / <mean> / <max> dBm` beside each strip. Show the weak signal advice also when the mean is below -90 dBm.
  Test: Add parser tests for the new fixture, the old fixture, an empty field and a bad number (`ParseError.badLine`). Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 33/40 (Use 6, Setup 8, Harmony 9, Safety 10, Effort S)

- [ ] Command availability from HELP in the macOS app
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/HelpReply.swift, macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, macos/RlcdCompanion/Tests/RlcdProtocolTests/HelpReplyTests.swift
  Goal: The app learns transport rules only from an `ERR` reply. Parse the `HELP` reply into `HelpReply` (word, `usb`, `ble`, `write`, `card`). Send `HELP` and `CONFIG ble_console` once after each new link. Disable each button whose command the active link refuses. Show the reason, for example `USB only` or `Needs ble_console=2`. Keep all buttons active when the panel gives no `HELP` reply.
  Test: Add tests against `tests/fixtures/help_reply_sample.txt` for each `ble` value at each `ble_console` level, for USB links, for an unknown word and for a missing reply. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 32/40 (Use 5, Setup 8, Harmony 9, Safety 10, Effort S)

- [ ] Signal strength statistics in the Android and Wear OS reception strips
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ReceptionReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ReceptionReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/ReceptionScreen.kt, scripts/check-protocol-sync.sh
  Goal: Needs "Signal strength statistics in the console command RECEPTION". Parse the three RSSI columns in the shared `ReceptionReply.kt` (`null` for an empty field and for the old header). Show the mean RSSI beside each strip on the phone and on the watch. Keep both copies equal except the `package` line.
  Test: Add parser tests for both fixtures, an empty field and a bad number (`ParseException`). Run `gradle testDebugUnitTest assembleDebug` in both projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 32/40 (Use 6, Setup 8, Harmony 9, Safety 9, Effort M)

- [ ] Command availability from HELP in the Android and Wear OS apps
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/HelpReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/HelpReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, scripts/check-protocol-sync.sh
  Goal: Both apps use the BLE console only. Add the shared `HelpReply.kt` with the same rules as the macOS entry. Send `HELP` and `CONFIG ble_console` once after each connection. Disable each write action that the active `ble_console` level refuses and show `Needs ble_console=2`. Hide each action with `ble` 0. Add `HelpReply.kt` to `FILES` of `scripts/check-protocol-sync.sh`.
  Test: Add `HelpReplyTest` in both projects against `tests/fixtures/help_reply_sample.txt` for each level and a missing reply. Run `gradle testDebugUnitTest assembleDebug` in both projects, `./scripts/check-protocol-sync.sh` and `./scripts/check-protocol-sync.sh --self-test`.
  Rank: Score 32/40 (Use 5, Setup 8, Harmony 10, Safety 9, Effort M)

- [ ] Calibration age section in the companion diagnostics reports
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/DiagnosticsReport.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/DiagnosticsReport.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/DiagnosticsReport.kt, the three `DiagnosticsReport` tests
  Goal: Add a section `Calibration age` to each diagnostics report. Write one line for each sensor (`<name>: <date> (<N> days)`, `not calibrated` for an empty date). Leave the section out when no `CALIB AGE` reply exists. Keep the order of the other sections.
  Test: Add report tests with the shared fixture, with a missing reply and with an empty date. Run `swift test` in `macos/RlcdCompanion` and `gradle testDebugUnitTest` in both Android projects.
  Rank: Score 31/40 (Use 4, Setup 8, Harmony 9, Safety 10, Effort S)

- [ ] Log file check in the macOS archive view
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/LogArchive.swift, macos/RlcdCompanion/Sources/RlcdProtocol/Replies.swift, macos/RlcdCompanion/Sources/RlcdCompanion/ArchiveView.swift, macos/RlcdCompanion/Tests/RlcdProtocolTests/LogArchiveTests.swift
  Goal: Add `VerifyReply` for `VERIFY name=<name> rows=<N> bad=<N> first_bad=<line|-->`. Add a `Check card files` button to `ArchiveView` on the USB link. Send `VERIFY` for each listed file in sequence. Show rows, bad rows and the first bad line in the file list. Mark a file with bad rows. Stop the run on a lost link.
  Test: Add parser tests against `tests/fixtures/verify_reply_sample.txt`, for `first_bad=--` and for a bad number. Add a plan test that sends one `VERIFY` for each listed file. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 31/40 (Use 5, Setup 8, Harmony 8, Safety 10, Effort S)

- [ ] Backup of config.ini before each write and console command CONFIG RESTORE
  Location: rlcd_panel/serial_console.h (`SerialConsoleRunner::commitConfig`, `SerialCommandRules`), rlcd_panel/sd_logger.h (`EventCode`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt
  Goal: A wrong `SET`, `SET COMMIT` or `SLOT REPLACE` overwrites the only copy of `config.ini`. Write the previous text to `/sdcard/config.bak` before each commit. Add the console command `CONFIG RESTORE`: write `config.bak` through `config.tmp` to `config.ini`, apply the config once and record `EventCode::CONFIG_RESTORE` 29 (`EventRing::MAX_CODE` 29). Reply `OK CONFIG RESTORE`, `ERR NO_BACKUP`, `ERR NO_CARD` or `ERR WRITE_FAILED`. Add the `SerialCommandRules` row (`ble` 2, `write` 1, `card` 1). A failed step changes no RTC state.
  Test: Add host tests with the fake `Storage`: a commit writes the old text to `config.bak`, a first commit without a file writes no backup, a restore applies the old values, a missing backup gives `ERR NO_BACKUP` and a failed write keeps both files. Update the `HELP` fixture. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 31/40 (Use 5, Setup 9, Harmony 8, Safety 9, Effort M)

- [ ] Calibration age warning in the Android and Wear OS apps
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/service/, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt
  Goal: Needs "Calibration age in the Android calibration screen". Post one Android notification `Calibrate <name>` for each sensor above 365 days, at most once in 30 days for each sensor. Open the calibration screen from the notification. On the watch, show the oldest age in the sensor health screen.
  Test: Add unit tests with an injected clock for the 30 day gate, an empty date and an empty slot. Run `gradle testDebugUnitTest assembleDebug` in both projects.
  Rank: Score 30/40 (Use 5, Setup 8, Harmony 8, Safety 9, Effort S)

- [ ] Restore buttons for CONFIG RESTORE in the macOS and Android apps
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Replies.swift (`ConsoleCommand`), macos/RlcdCompanion/Sources/RlcdCompanion/ConfigEditorView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/ConfigBackupScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt
  Goal: Needs "Backup of config.ini before each write and console command CONFIG RESTORE". Add `ConsoleCommand.configRestore` and an `Undo last change` button with a confirmation in both apps. Send `CONFIG` after the reply to refresh the form. Map `ERR NO_BACKUP` and `ERR READ_ONLY` to short texts.
  Test: Add command text and error text tests in both apps. Run `swift test` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 29/40 (Use 4, Setup 9, Harmony 9, Safety 7, Effort M)

## Priority 3: Display and Logging (Score 22–27)

- [ ] Full 31 rows in the console command DAYS
  Location: rlcd_panel/sd_logger.h (`SdLogCodec::collectDailyTailRows`, `DAYS_BYTES`), rlcd_panel/serial_console.h (`SerialConsoleRunner::showDays`), tests/test_firmware_logic.cpp
  Goal: A `daily_v7` row has up to 580 bytes, so the 16384-byte window holds fewer than 31 rows. Read a second window before the first one when the first window gives fewer than N rows and does not reach the file start. Join a line that crosses the two windows. Keep the reply format and the read limit of 32768 bytes for each file.
  Test: Add host tests with a fake file of 31 rows of 580 bytes: assert `BEGIN DAYS 31`, the oldest-first order and no duplicated row at the window border. Keep the tests of the short file and the previous year. Run the host unit tests.
  Rank: Score 27/40 (Use 5, Setup 5, Harmony 7, Safety 10, Effort S)

- [ ] Oldest calibration age in the panel diagnostics view
  Location: rlcd_panel/dashboard_view.h (`SystemInfo`, `DashboardView::formatCalibrationAge`), rlcd_panel/rlcd_panel.ino, tools/preview_scenes.h, tests/test_firmware_logic.cpp, docs/display_preview_diagnostics.png
  Goal: Show `CAL <N>D` for the oldest calibration date of a sensor with a reading, at scale 1 in the diagnostics view. Show `CAL --` without a date or with an untrusted RTC time. Read the NVS dates only when the diagnostics view renders. Do not change the RTC layout or `STATE_VERSION`.
  Test: Add host tests for the text of each case and for the pixel position against the other diagnostics lines. Regenerate the previews with `./scripts/generate-display-preview.sh` and inspect `docs/display_preview_diagnostics.png`. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 27/40 (Use 4, Setup 7, Harmony 7, Safety 9, Effort S)

- [ ] Year overview in the Android days screen
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/DaysScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/, android/RlcdPhone/app/src/test/java/com/rlcdpanel/phone/protocol/
  Goal: The macOS daily charts have a year overview. Add a `Year` tab to the Android days screen. Keep each received `DAYS` row in the local store with its date. Show the monthly minimum, maximum, mold hours and heat hours of one sensor. Show a gap for a month without rows.
  Test: Add unit tests for the month grouping, the gap month, a repeated date (the newer row wins) and the `daily_v5` rows with empty heat fields. Run `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 26/40 (Use 6, Setup 2, Harmony 8, Safety 10, Effort M)

- [ ] Seven-day telemetry history on the Wear OS watch
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/BleScanService.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/HistoryScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/
  Goal: The Android app keeps seven days of telemetry. The watch keeps a shorter room history. Keep one sample each 15 minutes for each tile for seven days in the local store. Drop older samples at each write. Add a `7 days` page to the history screen with the daily minimum and maximum of the focused room.
  Test: Add unit tests for the 15 minute gate, the drop of samples older than seven days, a clock that ran back and the daily minimum and maximum. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 25/40 (Use 6, Setup 2, Harmony 8, Safety 9, Effort M)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
