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

- [ ] Config keys tz_offset_min and tz_eu_dst for the panel time zone
  Area: feature, firmware, config
  Location: rlcd_panel/device_config.h (`DeviceConfigParser::KEYS`, `KEY_COUNT`, config trailer), rlcd_panel/ntp_sync.h (`TimeZone`), rlcd_panel/rlcd_panel.ino, rlcd_panel/power_manager.h (`STATE_VERSION`), rlcd_panel/wifi_config.example.h, docs/config.example.ini, macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ConfigSchema.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ConfigSchema.kt, tests/test_firmware_logic.cpp
  Goal: The time zone is a compile-time macro (`RLCD_TZ_STD_OFFSET_S`, `RLCD_TZ_EU_DST`). A user outside CET must build the firmware again. Add the key `tz_offset_min` (-720 to 840 in 15 minute steps, default 60) and the key `tz_eu_dst` (0 or 1, default 1). Store both at the end of the config trailer. Build each `TimeZone` from the keys. Use the macros only as the default values. Reject a value outside the range and a value that is not a multiple of 15. Add both keys to the template and to the three `ConfigSchema` files.
  Test: Add host tests for the parser limits, the 15 minute step, the RTC restore of the trailer bytes, the local time of `NtpTime` with offset -300 and DST 0, and `testConfigExampleTemplateInSync`. Run the host unit tests, `arduino-cli compile rlcd_panel`, `swift test` in `macos/RlcdCompanion` and `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch`.
  Rank: Score 34/40 (Use 7, Setup 9, Harmony 9, Safety 9, Effort M)

- [ ] Console command CRASH with the core dump summary
  Area: feature, firmware, console, diagnostics
  Location: rlcd_panel/serial_console.h (`SerialCommandKind`, `SerialConsoleRunner`, `SerialCommandRules`), rlcd_panel/rlcd_panel.ino, rlcd_panel/power_manager.h (`ResetReasonCodec`), tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt, tests/fixtures/crash_reply_sample.txt
  Goal: `STATUS` shows the count of abnormal resets, but not the cause. The partition table `app3M_fat9M_16MB` has a `coredump` partition, and the core writes a dump on a panic. Add `CRASH`. Read the summary with `esp_core_dump_get_summary`. Reply `CRASH task=<name> pc=<8 hex digits> cause=<N> bt=<hex list>` and the `CRC32` line, or `CRASH NONE` and the `CRC32` line without a dump. Add `CRASH CLEAR`, which erases the dump with `esp_core_dump_image_erase` and replies `OK CRASH CLEAR`. Format the reply in a host-testable function. Add `SerialCommandRules` rows: `CRASH` with `ble` 1, `write` 0, `card` 0, and `CRASH CLEAR` with `ble` 2, `write` 1, `card` 0.
  Test: Add host tests for a full summary, an empty backtrace, the backtrace limit, `CRASH NONE`, extra text (`ERR BAD_ARG`), `CRASH CLEAR` on BLE with `ble_console` 1 (`ERR READ_ONLY`) and the two `HELP` rows. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 9, Safety 10, Effort M)

## Priority 2: (Score 28–33)

- [ ] Crash summary in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift, macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/DiagnosticsReport.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/CrashReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/CrashReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt, scripts/check-protocol-sync.sh, tests/fixtures/crash_reply_sample.txt
  Goal: This entry needs the console command `CRASH`. Send `CRASH` after a `ResetWatch` notice and on a user action. Parse the reply with `CrashReply`. Show the task, the program counter and the backtrace in the diagnostics view and in the sensor health screens. Add the reply to the diagnostics report. Show a `Clear crash record` action with a confirmation, which sends `CRASH CLEAR`. Add `CrashReply.kt` to the shared files of `scripts/check-protocol-sync.sh`.
  Test: Add unit tests in the three apps that read `tests/fixtures/crash_reply_sample.txt` and test `CRASH NONE`, a bad hex value, a missing `CRC32` line and an `ERR` reply. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone` and `wearos/RlcdWatch`, and `scripts/check-protocol-sync.sh`.
  Rank: Score 32/40 (Use 4, Setup 9, Harmony 9, Safety 10, Effort M)

- [ ] Battery voltage calibration on the Wear OS watch
  Area: feature, wearos, calibration
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/BatteryCalReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/CalibrationScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, scripts/check-protocol-sync.sh, tests/fixtures/battery_cal_reply_sample.txt
  Goal: The macOS and Android apps send `BATTERY CAL <mV>`, but the watch cannot. Copy `BatteryCalReply.kt` from the phone and add it to the shared files of `scripts/check-protocol-sync.sh`. Add a voltage picker (2500 to 4400 mV in 10 mV steps) to the calibration screen. Send `BATTERY CAL <mV>` and show the panel value, the measured value and the proposal. Send `SET battery_offset_mv=<N>` only after a user action. Show the hint to calibrate on battery power.
  Test: Add `BatteryCalReplyTest.kt` to the watch with the fixture, a bad number, a missing proposal line and `ERR NO_BATTERY`. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch` and `scripts/check-protocol-sync.sh`.
  Rank: Score 30/40 (Use 4, Setup 9, Harmony 7, Safety 10, Effort S)

- [ ] Calibration report export in the Android app
  Area: feature, android, calibration
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/CalibrationReport.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/CalibrationScreen.kt, macos/RlcdCompanion/Sources/RlcdProtocol/CalibrationReport.swift
  Goal: Only the macOS app exports a calibration record. Port `CalibrationReport` to Kotlin with the same Markdown layout: the `VERSION` reply, the offset and gain keys of `CONFIG CHANGED`, the newest `SPREAD` reply, the `CALIB AGE` reply and the stored salt results, each with the UTC time of its read and `--` for a missing part. Add a `Share report` action to the calibration screen with `Intent.ACTION_SEND`.
  Test: Add `CalibrationReportTest.kt` with the fixtures `config_changed_reply_sample.txt`, `spread_reply_sample.txt` and `calib_age_reply_sample.txt`, with a missing part and with a key that is not a calibration key. Compare the Markdown text with the macOS test output for the same input. Run `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 29/40 (Use 3, Setup 8, Harmony 8, Safety 10, Effort M)

- [ ] Calibration due line in the Wear OS tile
  Area: feature, wearos, calibration
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/tile/ClimateTileService.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/CalibrationAgeDue.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/TelemetryCache.kt, wearos/RlcdWatch/app/src/test/java/com/rlcdpanel/watch/ClimateTileModelTest.kt
  Goal: The tile shows a battery forecast line, but no calibration state. Store the `cal=` mask of the newest `STATUS` read with its receive time in `TelemetryCache`. Show `Calibrate: <name>` in the tile for the first sensor with a set bit, and `+<N>` for more sensors. Show no line without a bit, for a mask older than 7 days and for an empty cache. Put the battery line first when both lines exist.
  Test: Add tests to `ClimateTileModelTest.kt` for one bit, three bits, mask 0, an old mask, an empty cache and both lines. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch`.
  Rank: Score 28/40 (Use 4, Setup 7, Harmony 7, Safety 10, Effort S)

- [ ] Battery change forecast in the macOS and Android widgets
  Area: feature, macos, android
  Location: macos/RlcdCompanion/Sources/RlcdWidget/RlcdWidget.swift, macos/RlcdCompanion/Sources/RlcdProtocol/WidgetSnapshot.swift, macos/RlcdCompanion/Sources/RlcdProtocol/BatteryForecast.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/ClimateWidgetModel.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/widget/WidgetSnapshotStore.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/BatteryForecast.kt
  Goal: The Wear OS tile shows `Battery: <name> <date>`, but the desktop and home screen widgets do not. Store the earliest forecast of `BatteryForecast` with its sensor in the widget snapshot after each forecast calculation. Show the line in both widgets when the date is at most 30 days ahead. Use the rules of the Wear OS tile for the date text and for a missing forecast.
  Test: Add unit tests for a date in 10 days, a date in 40 days, no forecast, an old snapshot without the field and the snapshot round trip. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 28/40 (Use 6, Setup 4, Harmony 8, Safety 10, Effort M)

## Priority 3: (Score 22–27)

- [ ] Low heap warning in the Android and Wear OS sensor health screens
  Area: feature, android, wearos, diagnostics
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt
  Goal: The macOS app shows a warning when the `largest=` value of the `MEMORY` line is below 16384 bytes (`MemoryMetrics.lowLargestBytes`). The Android and Wear OS screens show the values without a warning. Add `MemoryState.LOW_LARGEST_BYTES` with the same limit to the shared `StatusReply.kt`. Put the `⚠` mark before the heap text below the limit.
  Test: Add tests in both apps for 16383, 16384 and a missing line. Run `gradle testDebugUnitTest` in `android/RlcdPhone` and `wearos/RlcdWatch` and `scripts/check-protocol-sync.sh`.
  Rank: Score 26/40 (Use 2, Setup 7, Harmony 7, Safety 10, Effort S)

- [ ] CRC32 check of the console reply fixtures
  Area: tests, tech-debt, console
  Location: tests/test_scripts.sh, scripts/check-fixtures.sh, tests/fixtures/, .github/workflows/ci.yml
  Goal: The three app suites read the reply samples in `tests/fixtures/`, but no check proves that the `CRC32` line of each sample matches its bytes. A hand edit of a sample can make the apps accept a reply that the firmware never sends. Add `scripts/check-fixtures.sh`. Calculate the CRC-32 (IEEE) of the bytes after the first line up to the `CRC32` line of each `*_reply*_sample.txt` file. Print `BAD <file>` for each mismatch and exit 1. Add `--self-test` with a good and a bad sample. Run it in the CI job `Host tests`.
  Test: `tests/test_scripts.sh` runs the self-test and the check on the real fixtures. A changed byte in a copy of a sample gives exit 1. Run `tests/test_scripts.sh`.
  Rank: Score 25/40 (Use 1, Setup 5, Harmony 9, Safety 10, Effort S)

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
