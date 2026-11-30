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

- [x] Console command SLOT ADOPT for the nearest rejected sensor
  Area: feature, firmware, console
  Location: rlcd_panel/serial_console.h (`SerialCommandKind`, `SerialConsoleRunner::replaceSlot`, `SerialCommandRules`), rlcd_panel/switchbot_ble.h (`RejectLog`), tests/test_firmware_logic.cpp, tests/fixtures/help_reply_sample.txt, tests/fixtures/slot_adopt_reply_sample.txt
  Goal: A new sensor must go into a slot without a typed MAC. Add `SLOT ADOPT <N>` (N 1 to 10, no leading zero). Select the `RejectLog` entry with the strongest RSSI and the reason `UNASSIGNED`, `FULL` or `WEAK`. Require at least -70 dBm and a gap of 10 dB or more to the second entry. Write the MAC through the `SLOT REPLACE` path and reply `OK SLOT ADOPT <N> <MAC> <RSSI>`. Reply `ERR NO_CANDIDATE` without a valid entry and `ERR AMBIGUOUS` for a gap below 10 dB. Keep the `SLOT REPLACE` errors. Add a `SerialCommandRules` row with `ble` 2, `write` 1 and `card` 1.
  Test: Add host tests for the selection, -71 dBm, a gap of 9 dB, a `JUMP` or `DISABLED` entry, an empty log, a duplicate MAC, a bad argument and the `HELP` row. Run the host unit tests and `arduino-cli compile rlcd_panel`.
  Rank: Score 35/40 (Use 5, Setup 10, Harmony 10, Safety 10, Effort M)

- [ ] Adopt the nearest sensor in the three apps
  Area: feature, macos, android, wearos
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Replies.swift (`ConsoleCommand`), macos/RlcdCompanion/Sources/RlcdCompanion/ScannerView.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/SlotAdoptCommand.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/RejectsScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/SlotAdoptCommand.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/RejectsScreen.kt, scripts/check-protocol-sync.sh
  Goal: Needs "Console command SLOT ADOPT for the nearest rejected sensor". Add the button `Adopt nearest sensor` with a slot picker and a confirmation. Send `SLOT ADOPT <N>`, then `STATUS`. Show the MAC and the RSSI of the reply. Show `No sensor near the panel` for `ERR NO_CANDIDATE` and `Move the other sensors away` for `ERR AMBIGUOUS`. Hide the button when `HELP` gives no `SLOT ADOPT` row. Keep the Kotlin copies equal except the `package` line.
  Test: Add parser and command tests against `tests/fixtures/slot_adopt_reply_sample.txt`, for each error reply and for a `HELP` reply without the row in the three apps. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`, `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 34/40 (Use 5, Setup 10, Harmony 10, Safety 9, Effort M)

## Priority 2: Configuration and Control (Score 28–33)

- [ ] Config key rssi_low_dbm for the weak signal badge
  Area: feature, firmware, config
  Location: rlcd_panel/device_config.h (`DeviceConfigParser::KEYS`, `KEY_COUNT`), rlcd_panel/power_manager.h (`PersistentState::recordReceptionChanges`, `STATE_VERSION`), docs/config.example.ini, macos/RlcdCompanion/Sources/RlcdProtocol/ConfigSchema.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/ConfigSchema.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/ConfigSchema.kt, tests/test_firmware_logic.cpp
  Goal: The `R` badge uses only the reception rate. A sensor with a good rate and a weak mean RSSI gives no badge. Add the key `rssi_low_dbm` (0 is off, else -100 to -70 dBm, default 0; 1 byte `int8` at the end of the config trailer). Set the `reception_low` bit also when the mean RSSI of 12 or more received scans is below the limit. Release the RSSI part 5 dB above the limit. Keep the `RECEPTION_LOW` event rules. Increase `KEY_COUNT` and `STATE_VERSION` by one. Add the key to the template and to the three `ConfigSchema` files.
  Test: Add host tests for the range, the default, the RTC round trip, the limit, one dBm below, the release margin, limit 0 and fewer than 12 received scans. Run the host unit tests, `./scripts/generate-display-preview.sh`, `arduino-cli compile rlcd_panel`, `swift test` in `macos/RlcdCompanion` and `./scripts/check-protocol-sync.sh`.
  Rank: Score 31/40 (Use 5, Setup 8, Harmony 9, Safety 9, Effort M)

- [x] Heat tile notification in the macOS and Android apps
  Area: feature, macos, android
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/HeatWatch.swift, macos/RlcdCompanion/Sources/RlcdCompanion/AppModel.swift, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/HeatWatch.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/MainActivity.kt
  Goal: The apps parse the `LATCH` field `heat=`, but no app sends a notice. Add `HeatWatch` with the edge rules of `DryWatch`. Post one notification `Heat: <name>` for each rising bit after a `STATUS` read. Post nothing for the first read after the app start and for a missing field. Use the sensor names of `DeviceConfig::nameForMac` from the `STATUS` reply.
  Test: Add unit tests for a rising bit, a falling bit, an equal mask, the first read and a missing field in both apps. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion` and `gradle testDebugUnitTest assembleDebug` in `android/RlcdPhone`.
  Rank: Score 30/40 (Use 7, Setup 4, Harmony 9, Safety 10, Effort S)

- [ ] Calibration due badge on the dashboard tiles
  Area: feature, firmware, calibration, display
  Location: rlcd_panel/serial_console.h (`CalibrationAge`, `SerialStatusSnapshot`), rlcd_panel/power_manager.h (`PersistentState`, `STATE_VERSION`), rlcd_panel/dashboard_view.h (`SystemInfo`, `DashboardView::render`), rlcd_panel/rlcd_panel.ino, tools/preview_scenes.h, tests/test_firmware_logic.cpp
  Goal: The panel shows the calibration age only in the diagnostics view. Add `PersistentState::calib_due` (2 bytes just before the checksum, bit 0 onboard, bits 1 to 10 slots). Set a bit when the NVS date of a sensor with a reading is older than `calib_max_age_d`. Calculate the mask at each hourly write and after each calibration stamp, not on each render. Clear it for limit 0, an untrusted RTC time and an unknown date. Draw the inverted `A` badge after the `F` badge. Append ` cal=<3 hex digits>` to the `STATUS` line `LATCH`. Increase `STATE_VERSION` by one. Add `docs/display_preview_calib_due.png`.
  Test: Add host tests for the mask at the limit and one day above, limit 0, an empty slot, an unknown date, the RTC round trip, a bit of an empty slot in the restore, the badge and the `LATCH` field. Run the host unit tests, `./scripts/generate-display-preview.sh` and `arduino-cli compile rlcd_panel`.
  Rank: Score 29/40 (Use 5, Setup 8, Harmony 8, Safety 8, Effort M)

## Priority 3: Display and Logging (Score 22–27)

- [ ] Heat tile vibration on the Wear OS watch
  Area: feature, wearos
  Location: wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/HeatWatch.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/MainActivity.kt, scripts/check-protocol-sync.sh
  Goal: Needs "Heat tile notification in the macOS and Android apps". Copy `HeatWatch.kt` of the phone to the watch and add it to the protocol sync list. After each `STATUS` read, post `Heat: <name>` and vibrate once for each rising bit of `heat=`. Use the heat pattern of `AlertVibration`.
  Test: Add unit tests for a rising bit, an equal mask and a missing field. Run `gradle testDebugUnitTest assembleDebug` in `wearos/RlcdWatch` and `./scripts/check-protocol-sync.sh`.
  Rank: Score 27/40 (Use 6, Setup 3, Harmony 8, Safety 10, Effort S)

- [ ] Calibration due mask in the macOS sensor health table
  Area: feature, macos, calibration
  Location: macos/RlcdCompanion/Sources/RlcdProtocol/Diagnostics.swift (`LatchMetrics`), macos/RlcdCompanion/Sources/RlcdCompanion/DiagnosticsView.swift, macos/RlcdCompanion/Sources/RlcdProtocol/SensorHealth.swift
  Goal: Needs "Calibration due badge on the dashboard tiles". Parse ` cal=<3 hex digits>` of the `STATUS` line `LATCH` (`nil` for a missing field, `ParseError.badLine` for a bad value). Show `Calibration due` with a warning symbol in each `Sensor health` row with a set bit. The table then needs no `CALIB AGE` read.
  Test: Add parser tests for a set bit, `000`, a missing field and a bad value, and a row test for the text. Run `swift test` and `swift build -c release` in `macos/RlcdCompanion`.
  Rank: Score 26/40 (Use 4, Setup 7, Harmony 6, Safety 9, Effort S)

- [ ] Calibration due mask in the Android and Wear OS sensor health screens
  Area: feature, android, wearos, calibration
  Location: android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/protocol/StatusReply.kt, android/RlcdPhone/app/src/main/java/com/rlcdpanel/phone/SensorHealthScreen.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/protocol/StatusReply.kt, wearos/RlcdWatch/app/src/main/java/com/rlcdpanel/watch/SensorHealthScreen.kt
  Goal: Needs "Calibration due badge on the dashboard tiles". Parse ` cal=<3 hex digits>` of the `STATUS` line `LATCH` in both `StatusReply` parsers (`null` for a missing field, `ParseException` for a bad value). Show `Calibration due` with a warning symbol in each sensor row with a set bit. Keep the shared Kotlin code equal except the `package` line.
  Test: Add parser tests for a set bit, `000`, a missing field and a bad value in both apps. Run `gradle testDebugUnitTest assembleDebug` in both Android projects and `./scripts/check-protocol-sync.sh`.
  Rank: Score 25/40 (Use 4, Setup 6, Harmony 6, Safety 9, Effort S)

## Rules for ranking

Rate each entry with the feature model. The model has four criteria. Each criterion has a value from 0 to 10. The total score is the sum, with a maximum of 40.
Effort does not add to the total. Give the effort as a size: S (one small pull request), M (one large pull request), L (several pull requests).

**Feature model:**
1. **Use:** How much does the feature help the user in daily climate monitoring? (0–10)
2. **Setup:** How much does it help the user configure, calibrate, or troubleshoot the device? (0–10)
3. **Harmony:** How many existing hardware components, firmware modules, and companion app modules (`macos/RlcdCompanion`, `wearos/RlcdWatch`, `android/RlcdPhone`) does it use or extend? (0–10)
4. **Safety:** How small is the risk of power drain, corruption, hardware wear, or data loss? 10 means no risk. (0–10)
