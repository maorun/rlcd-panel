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

- [ ] Console command BATTERY CAL for the battery voltage offset
  Area: feature, firmware, console, calibration
  Location: rlcd_panel/serial_console.h (`SerialCommandKind`, `SerialConsoleRunner`, `SerialCommandRules`), rlcd_panel/battery_monitor.h (`BatteryMonitor::readAveraged`), rlcd_panel/rlcd_panel.ino, tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt, tests/fixtures/battery_cal_reply_sample.txt
  Goal: The user sets `battery_offset_mv` only by a guess. Add `BATTERY CAL <mV>` (mV 2500 to 4400, no leading zero). Read the cell with `readAveraged` and the active `battery_offset_mv`. Reply `BATTERY CAL measured=<mV> panel=<mV> offset=<N>`, the proposal line `battery_offset_mv=<N>` (the active offset plus the measured value minus the panel value, clamped to -300 to 300) and the `CRC32` line. Reply `ERR BAD_ARG` for a value outside the range, a leading zero, a non-digit and extra text. Do not change the config. Add a `SerialCommandRules` row with `ble` 1, `write` 0 and `card` 0.
  Test: Add host tests for the proposal, the clamp at -300 and 300, the active offset, 2499, 4401, a leading zero, extra text and the `HELP` row. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 9, Safety 10, Effort S)

## Priority 2: (Score 28–33)

- [ ] Abnormal reset notice in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/ResetWatch.swift, macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ResetWatch.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ResetWatch.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt, scripts/check-protocol-sync.sh
  Goal: The apps show the `RESET` line, but a crash of the panel stays hidden. Add `ResetWatch` with the edge rules of `HeatWatch`. Report one notice when the `abnormal=` count of a `STATUS` read is higher than the count of the read before. Use the text `Panel restarted after <reason>`. Report nothing for the first read after the app start, for `abnormal=--`, for an equal count and for a missing line. Post a notification on macOS and Android. Vibrate once and show the text in the Wear OS sensor health screen. Add `ResetWatch.kt` to the shared files of `scripts/check-protocol-sync.sh`.
  Test: Add unit tests for a higher count, an equal count, a lower count, the first read, `--` and a missing line in the three apps. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone` and `wearos/RlcdWatch`, and `scripts/check-protocol-sync.sh`.
  Rank: Score 33/40 (Use 6, Setup 8, Harmony 9, Safety 10, Effort M)

- [ ] Battery voltage calibration in the macOS and Android apps
  Area: feature, macos, android, calibration
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Calibration.swift, macos/RlcdCompanion/Sources/RlcdCompanion/CalibrationView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/BatteryCalReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/CalibrationScreen.kt, tests/fixtures/battery_cal_reply_sample.txt
  Goal: This entry needs the console command `BATTERY CAL`. Add a field for the voltage that the user measures with a multimeter. Send `BATTERY CAL <mV>` and parse the reply with `BatteryCalReply`. Show the panel value, the measured value and the proposal. Apply the proposal through `ConfigBatch` only after a user action. Throw `ParseError.badLine` or `ParseException` for a bad number, a missing proposal line and a wrong `CRC32` line.
  Test: Add unit tests in both apps that read `tests/fixtures/battery_cal_reply_sample.txt` and test a bad number, a missing line and an `ERR BAD_ARG` reply. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 30/40 (Use 4, Setup 9, Harmony 8, Safety 9, Effort M)

- [ ] Config warnings on the Wear OS watch
  Area: feature, wearos, config
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/ConfigChangedScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/PanelConfig.kt, wearos/RlcdWatch/app/src/test/java/com/rlcdpanel/watch/ConfigChangedScreenTest.kt
  Goal: The watch parses the `WARN` lines of `CONFIG` into `ConfigReply.warnings`, but no screen shows them. Show one card for each warning above the changed keys in `ConfigChangedScreen`. Use the texts of the macOS and Android config editors for `DOOR_IS_OUTDOOR`, `WALL_WITHOUT_OUTDOOR`, `NIGHT_SHORTER` and `OUTDOOR_ALERTS`. Show the raw reason for an unknown reason. Show no card without a warning.
  Test: Add unit tests for each known reason, an unknown reason and an empty list. Use `tests/fixtures/config_reply_warn_sample.txt`. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 28/40 (Use 3, Setup 8, Harmony 7, Safety 10, Effort S)

## Priority 3: (Score 22–27)

- [ ] Unit tests for shared protocol files without tests
  Area: tests, android, wearos
  Location: wearos/RlcdWatch/app/src/test/java/com/rlcdpanel/watch/protocol/, android/RlcdPhone/app/src/test/java/com/rlcdpanel/phone/protocol/
  Goal: `scripts/check-protocol-sync.sh` keeps the shared protocol files equal, but some files have tests in one app only. Copy `ConfigBackupTest.kt` and `ConfigBackupReplyTest.kt` to the watch. Add `SensorHealthTest.kt` and `EventCsvTest.kt` to the watch. Add `RtcTrimReplyTest.kt` and `SignalMeterTest.kt` to the phone. Do not change production code.
  Test: Each new test fails when the tested rule changes. Run `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch` and `scripts/check-protocol-sync.sh`.
  Rank: Score 25/40 (Use 2, Setup 5, Harmony 8, Safety 10, Effort M)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
