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

- [x] Signal strength column in the console command REJECTS
  Area: feature, firmware, console
  Location: rlcd_panel/switchbot_ble.h (`RejectLog`, `SwitchBotRegistry::upsert`), rlcd_panel/power_manager.h (`PersistentState::reject_log`, `STATE_VERSION`), rlcd_panel/serial_console.h (`SerialConsoleRunner::showRejects`), tests/test_firmware_logic.cpp, tests/fixtures/rejects_reply_sample.txt
  Goal: The Wear OS slot replace and the macOS rejects box take a new MAC from `REJECTS`, but the user cannot see which rejected sensor is near. Store the strongest RSSI of each MAC in `RejectLog::Entry` (`int8`, a later packet with a stronger RSSI replaces it). Add the column `rssi` after `count` to the header and to each row. Make the RTC block 81 bytes and increase `STATE_VERSION` by one. Reject an RSSI above 0 dBm and a stray RSSI byte in an unused entry in the restore. Keep the old fixture as a sample for the app parsers and add `tests/fixtures/rejects_rssi_reply_sample.txt`.
  Test: Add host tests for the strongest RSSI of a MAC, the RTC round trip, each rejected byte, a `STATE_VERSION` of the old layout and the new fixture. Run the host unit tests, `./scripts/generate-display-preview.sh` and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 9, Safety 10, Effort M)

- [ ] Sort rejected sensors by signal strength in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/RejectsReply.swift, macos/RlcdCompanion/Sources/RlcdCompanion/ScannerView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/RejectsReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/RejectsScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/RejectsReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/SlotReplaceCommand.kt
  Goal: Needs "Signal strength column in the console command REJECTS". Accept the old header and the header with `rssi` in each `RejectsReply` parser (`nil` or `null` for the old header). Show `<N> dBm` in each rejects row. Sort the slot replace candidates of the watch strongest first, and put a candidate without an RSSI last. Keep the Kotlin copies equal except the `package` line.
  Test: Add parser tests against both fixtures, for a positive RSSI, a bad number and a wrong column count in the three apps. Add a test for the candidate order on the watch. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 10, Safety 9, Effort M)

## Priority 2: Configuration and Control (Score 28–33)

- [x] Quick co-location check in the Android and Wear OS apps
  Area: feature, android, wearos, calibration
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/SpreadCommand.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/SpreadReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/SpreadCommand.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/SpreadReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SpreadScreen.kt
  Goal: The firmware has `SPREAD QUICK` (one hour of five-minute means on USB power), but no app sends it. Add a `Quick (1 h)` choice to the co-location screens of the phone and the watch. Send `SPREAD QUICK`. Parse `SKIP samples=<n>` as a skip with the sample count, and show `Needs USB power` when the count stays 0. Use the same proposal and apply path as `SPREAD`. Keep the Kotlin copies equal except the `package` line.
  Test: Add unit tests against `tests/fixtures/spread_quick_reply_sample.txt`, for `SKIP samples=5`, for `ERR BAD_ARG` of an older firmware and for the command text. Run `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 33/40 (Use 4, Setup 10, Harmony 9, Safety 10, Effort M)

- [x] Quick co-location check in the macOS calibration view
  Area: feature, macos, calibration
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Replies.swift (`ConsoleCommand`), macos/RlcdCompanion/Sources/RlcdProtocol/Calibration.swift, macos/RlcdCompanion/Sources/RlcdCompanion/CalibrationView.swift, macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift
  Goal: Add `Quick (1 h)` to the `SPREAD` window picker of `CalibrationView`. Send `SPREAD QUICK` through a new `ConsoleCommand.spreadQuick`. Parse `SKIP samples=<n>` and show `<n> of 12 samples`. Apply the proposals through `ConfigBatch` like `SPREAD`. Show `Needs USB power` when the `STATUS` line `POWER` gives `src=BAT`.
  Test: Add tests against `tests/fixtures/spread_quick_reply_sample.txt`, for `SKIP samples=0` and `SKIP samples=11`, and for the command text. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 32/40 (Use 4, Setup 10, Harmony 8, Safety 10, Effort S)

- [ ] Weak mean signal advice in the Android and Wear OS reception screens
  Area: feature, android, wearos
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ReceptionWatch.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ReceptionWatch.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/ReceptionScreen.kt
  Goal: The macOS reception strip warns when the mean RSSI is below -90 dBm, also at a good rate. The phone and the watch show only the mean. Add `ReceptionWatch.WEAK_MEAN_BELOW_DBM` (-90) and `hasWeakMean(row)` to the shared Kotlin file. Show the warning symbol and the text `Move the sensor nearer` for a weak mean. A row without RSSI values gives no warning.
  Test: Add unit tests for -91, -90 and a row without RSSI values, and for the advice text. Run `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 32/40 (Use 6, Setup 8, Harmony 8, Safety 10, Effort S)

- [ ] Config key calib_max_age_d for the calibration age limit
  Area: feature, firmware, config, calibration
  Location: rlcd_panel/device_config.h (`DeviceConfigParser::KEYS`, `KEY_COUNT`), rlcd_panel/serial_console.h (`SelfTestChecks`, `MAX_CALIB_AGE_DAYS`), rlcd_panel/dashboard_view.h (`formatCalibrationAge`), rlcd_panel/power_manager.h (`STATE_VERSION`), docs/config.example.ini, macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift, tests/test_firmware_logic.cpp
  Goal: The calibration age limit is fixed at 365 days. Add the key `calib_max_age_d` (0 is off, else 90 to 730 days, default 365; 2 bytes at the end of the config trailer). Use it in the `SELFTEST` row `calib`. Draw the `CAL <N>D` line of the diagnostics view inverted when the age is above the limit. Increase `KEY_COUNT` and `STATE_VERSION` by one. Add the key to the template and to `ConfigSchema.entries`.
  Test: Add host tests for the range, the default, the RTC round trip, the `SELFTEST` row at the limit and one day above, and limit 0. Run the host unit tests, `./scripts/generate-display-preview.sh`, `arduino-cli compile rlcd_panel` and `swift test` in `macos/RlcdCompanion`.
  Rank: Score 30/40 (Use 4, Setup 9, Harmony 8, Safety 9, Effort M)

- [x] Calibration age vibration on the Wear OS watch
  Area: feature, wearos, calibration
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/service/CalibrationAgeNotice.kt
  Goal: The macOS and Android apps send a notice for a calibration age above 365 days. The watch shows the age only on the calibration screen. Port the due rule of `CalibrationAgeNotice` to a shared protocol file. After each `CALIB AGE` read, vibrate once and show `Calibrate <room>` for each sensor above the limit with the `STATUS` state `OK`, `STALE` or `BATLOW`. Keep a 30-day quiet time for each sensor in `SharedPreferences`.
  Test: Add unit tests with an injected clock for the first notice, the quiet time, 365 and 366 days, an empty slot and a row without days. Run `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 29/40 (Use 4, Setup 8, Harmony 7, Safety 10, Effort S)

## Priority 3: Display and Logging (Score 22–27)

- [ ] Calibration age limit from the config in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Calibration.swift (`CalibrationAgeRow`, `CalibrationAgeWatch`), android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/CalibrationReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ConfigSchema.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/CalibrationReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ConfigSchema.kt
  Goal: Needs "Config key calib_max_age_d for the calibration age limit". The apps use a fixed limit of 365 days. Read `calib_max_age_d` from the cached `CONFIG` reply and use it for the warning symbol and the notices. Limit 0 gives no warning. A missing key (older firmware) keeps 365 days. Add the key to the Kotlin `ConfigSchema`.
  Test: Add unit tests for limit 90, limit 0, a missing key and the limit plus one day in the three apps. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 27/40 (Use 3, Setup 7, Harmony 8, Safety 9, Effort M)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
