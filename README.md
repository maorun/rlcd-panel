# rlcd-panel

[![CI](https://github.com/maorun/rlcd-panel/actions/workflows/ci.yml/badge.svg)](https://github.com/maorun/rlcd-panel/actions/workflows/ci.yml)

Standalone `Arduino CLI` (`ESP32-S3`) firmware for the **Waveshare ESP32-S3-RLCD-4.2** reflective LCD panel (`B0GF23YC3Y`) that directly receives BLE advertisements from up to five **SwitchBot IP65 Indoor/Outdoor Thermo-Hygrometers** (`WoIOSensor`, `B0DXPHZMMP`) and reads the onboard `SHTC3` climate sensor.

## Target Hardware

| Component | Model / ASIN | Details |
| :--- | :--- | :--- |
| **Display & MCU Board** | Waveshare `ESP32-S3-RLCD-4.2` (`B0GF23YC3Y`) | `ESP32-S3-WROOM-1-N16R8` (16 MB Flash, 8 MB Octal PSRAM), 4.2" `ST7305` RLCD (400×300, 1-bpp monochrome, no backlight), onboard `SHTC3`, `PCF85063A` RTC, `ES8311` + `ES7210` audio, `MicroSD`, 18650 charger |
| **External BLE Sensors (3×)** | SwitchBot IP65 Indoor/Outdoor Thermo-Hygrometer (`WoIOSensor`, `B0DXPHZMMP`); also SwitchBot Meter (`0x54`) and Meter Plus (`0x69`); also Xiaomi thermometers (for example `LYWSD03MMC`) with ATC or pvvx custom firmware | Unencrypted BLE advertisements (`Company ID 0x0969` Manufacturer Data + `UUID 0xFD3D` Service Data). The Meter and Meter Plus send all values in the Service Data only. Xiaomi sensors with ATC (13 bytes) or pvvx (15 bytes) firmware send `UUID 0x181A` Service Data. |

## Internal Onboard GPIO Mapping (`ESP32-S3-RLCD-4.2`)

| Bus / Peripheral | Chip | Signal | GPIO | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **RLCD Display (SPI)** | `ST7305` | `SCK` / `MOSI` / `CS` / `DC` / `RST` / `TE` | `GPIO11` / `GPIO12` / `GPIO40` / `GPIO5` / `GPIO41` / `GPIO6` | 400×300 monochrome (15,000-byte framebuffer, 2×4 block byte packing) |
| **Shared I²C Bus** | `SHTC3` (`0x70`), `PCF85063A` (`0x51`), `ES8311` (`0x18`), `ES7210` (`0x40`) | `SDA` / `SCL` | `GPIO13` / `GPIO14` | Shared internal and rear-header I²C bus |
| **MicroSD Card** | `SD_MMC` (1-bit mode) | `CLK` / `CMD` / `D0` | `GPIO38` / `GPIO21` / `GPIO39` | Call `SD_MMC.setPins(38, 21, 39)` before `SD_MMC.begin("/sdcard", true)` |
| **Audio I²S** | `ES8311` / `ES7210` | `DOUT` / `BCLK` / `DIN` / `MCLK` / `LRCLK` / `PA_CTRL` | `GPIO8` / `GPIO9` / `GPIO10` / `GPIO16` / `GPIO45` / `GPIO46` | Speaker DAC and dual-microphone array |
| **Buttons & Battery** | Onboard | `BOOT` / `KEY` / `BAT_ADC` | `GPIO0` / `GPIO18` / `GPIO4` | Buttons active-low; battery voltage divider `3.0×` (monitored in header bar and onboard tile) |

## Hardware Buttons & Download Mode

The Waveshare `ESP32-S3-RLCD-4.2` has three physical push buttons arranged in a row along the **top edge** of the board:

![Hardware Buttons Diagram](docs/board_buttons.png)

| Position (Top Edge, L → R) | Button | Mapping | Function |
| :--- | :--- | :--- | :--- |
| **1. Links (Left)** | `BOOT` | `GPIO0` (Active Low) | ROM Bootloader / Download Mode |
| **2. Mitte (Middle)** | `PWR` | Power-Management | **Klick:** Einschalten / Wake<br>**Gedrückt halten (> 5 s):** Ausschalten |
| **3. Rechts (Right)** | `KEY` | `GPIO18` (Active Low) | Frei programmierbare Benutzertaste |

### Manuell in den Download Mode (Flash-Modus) versetzen

Wenn der `esptool`-Upload den Fehler `Wrong boot mode detected` meldet:

1. **Board ausschalten:** Entweder `PWR` (mittlere Taste) lange gedrückt halten oder das USB-Kabel abziehen.
2. **`BOOT`-Taste (linke Taste) gedrückt halten.**
3. **Board einschalten:** Entweder kurz auf `PWR` (mittlere Taste) klicken oder das USB-Kabel einstecken.
4. **`BOOT`-Taste loslassen.**

Der ESP32-S3 befindet sich nun im ROM Download Mode (`0x0`) und akzeptiert Flash-Vorgänge über `esptool` / `arduino-cli`.

## Rear 2×8 Expansion Header Layout

### Left Header Side (Pins 1–8, Row 1)

| Pin | Label | ESP32-S3 Function |
| :--- | :--- | :--- |
| **1** | `VBUS` | 5 V USB Supply |
| **2** | `GND` | Ground |
| **3** | `GPIO19` | `USB_D-` |
| **4** | `GPIO20` | `USB_D+` |
| **5** | `GPIO43` | `U0TXD` |
| **6** | `GPIO44` | `U0RXD` |
| **7** | `GPIO13` | `I2C_SDA` |
| **8** | `GPIO14` | `I2C_SCL` |

### Right Header Side (Pins 1–8, Row 2)

| Pin | Label | ESP32-S3 Function |
| :--- | :--- | :--- |
| **1** | `3V3` | 3.3 V Regulated Supply |
| **2** | `GND` | Ground |
| **3** | `GPIO0` | `BOOT` (Strapping Pin, Active Low) |
| **4** | `GPIO1` | Free GPIO / `ADC1_CH0` |
| **5** | `GPIO2` | Free GPIO / `ADC1_CH1` |
| **6** | `GPIO3` | Free GPIO / `ADC1_CH2` |
| **7** | `GPIO17` | Free GPIO |
| **8** | `GPIO18` | `KEY` Button (Active Low) |

## Display Views

The panel renders five views. The `KEY` button on `GPIO18` (active low, internal pull-up) cycles them in this fixed order: **Dashboard → Sensor Stats → System Diagnostics → Audio Spectrum → Climate Chart → Dashboard**. The source of truth is `DisplayMode` in `rlcd_panel/button_handler.h`, the pin is `PIN_BTN_KEY` in `rlcd_panel/board_pins.h`. All images below are bit-exact renderings from `./scripts/generate-display-preview.sh` with fixed sample data.

### Mode 0: Dashboard

![Dashboard view](docs/display_preview_dashboard.png)

One to six climate tiles: the onboard `SHTC3` and up to five external sensors. A slot gets a tile when it holds a reading, has a fixed MAC (`slotN_mac`) or has a name (`slotN_name`). The grid adapts to the tile count: one tile fills the area, two tiles stand side by side, three tiles are one wide tile above two, four tiles are a 2x2 grid, five tiles are two above three narrow tiles, and six tiles are a 2x3 grid. Each tile shows temperature, humidity, battery, and 24-hour trend curves (the small tiles show the humidity curve, the large tiles also show the temperature curve). A `STALE <age>` badge marks a SwitchBot sensor without a recent packet; the age is the whole hours since the last packet (`1H` to `99H`, `>99H` above, minimum `1H`). A narrow tile shows the age only. The text changes once an hour, so the frame skip still works. The stats view keeps its text. A tile shows the inverted badge `V` for humid air (`ventilate_limit_rh`) and the inverted badge `D` for dry air. The key `door_ref_slot` (0 is off, 2 to 5) selects an adjacent sensor slot for door ventilation of slot 1 based on absolute humidity difference. The key `dry_alert_limit_rh` (0 is off, else 20 to 45 %RH) sets the `D` badge at or below the limit and releases it 3 %RH above. Only tiles in `climate_alert_tiles` count, and an empty or stale tile shows no badge. The badge has no chime. The header shows the title, the clock, and the battery level of the panel. This is the default view after a power-on.

| 1 tile | 2 tiles | 6 tiles |
|---|---|---|
| ![1 tile](docs/display_preview_tiles1.png) | ![2 tiles](docs/display_preview_tiles2.png) | ![6 tiles](docs/display_preview_tiles6.png) |

The first page of the sensor stats view shows slots 1 to 3, and a second page shows slots 4 and 5. The CSV logs cover the onboard sensor and slots 1 to 5. The offset keys (`slotN_temp_offset_c`, `slotN_rh_offset_pct`) exist for slots 1 to 5. The BLE telemetry frame carries four tiles.

### Mode 1: Sensor Stats

![Sensor Stats view](docs/display_preview_stats.png)

When slot 4 or slot 5 is active, a short `KEY` press selects the other page (`1/2`, `2/2` in the title). A hold of 2 s changes the view.

![Sensor Stats view, page 2](docs/display_preview_stats2.png)

One text block per SwitchBot sensor with `RSSI`, `MAC` address, received packet count (`PKT`), and the age of the last packet (`AGE`). The `MOLD <N>H` text at the right of the `MAC` line shows the hours of the last 24 hours above `mold_alert_limit_rh` (`MOLD --` for an empty or stale slot or fewer than 2 samples). The `FEELS <T>C` text at the right of the first line shows the heat index (NOAA Rothfusz regression with both NOAA corrections) of the sensor in the unit `temp_unit`. Below 26.7 C or below 40 %RH it equals the air temperature. An empty or stale slot and an invalid reading show `FEELS --`. The `AH <N.N>G` text at the right of the record line shows the absolute humidity in g/m3 (`AH --` for an empty or stale slot or an invalid reading). The firmware does not draw it when it would come closer than 4 px to the record text. The last line shows the onboard battery voltage.

### Mode 2: System Diagnostics

![System Diagnostics view](docs/display_preview_diagnostics.png)

Power source (battery or USB), battery voltage and percentage, free heap, and uptime.

### Mode 3: Audio Spectrum

![Audio Spectrum view](docs/display_preview_spectrum.png)

32 bars show the sound spectrum from 100 Hz to 8 kHz on a log axis, with a peak marker above each bar and the labels `100`, `1K` and `8K`. The view captures 1 s of audio on entry. A short `KEY` press in this view captures again. A hold of 2 s changes the view. Timer wakeups keep the microphones off, so a timer redraw of this view shows `NO DATA`.

### Mode 4: Climate Chart

![Climate Chart view](docs/display_preview_chart.png)

The view shows the name of one sensor, a 360 x 90 px temperature curve and a 360 x 90 px humidity curve of the last 24 hours. Each curve has its minimum and maximum. A short `KEY` press selects the next sensor (onboard, then the five external slots, then onboard again). A hold of 2 s changes the view. A sensor with fewer than 2 samples shows `NO DATA`. The view reads only the RTC histories, so it needs no sensor read and no microphone.

### Mode 5: Week Chart

![Week Chart view](docs/display_preview_chart_week.png)

The view shows the name of one sensor and, for the last 7 days, one bar for each day from the daily minimum to the daily maximum: temperature above, humidity below. The weekday labels come from the RTC. The newest day is at the right edge. A day without samples leaves a gap. A short `KEY` press selects the next sensor (as in the climate chart), and a hold of 2 s changes the view. The firmware stores the previous day at the first hourly write after local midnight, so the first day appears after the first midnight with a valid RTC time. The view reads only the RTC memory, so it needs no sensor read, no microphone and no card.

### Low Battery Alert

![Low battery alert on the dashboard](docs/display_preview_low_battery.png)

(Inactive on the USB-only firmware: the panel battery ADC check is off.) If the battery is low, an inverted warning banner replaces the header bar in every view. The preview shows the banner on the dashboard. The alert uses hysteresis, so it does not flicker around the threshold.

### Switching Views with the `KEY` Button

1. Press `KEY` (`GPIO18`) once. A debounced press (30 ms) moves to the next view.
2. The board stays awake, so each press redraws the next view at once (the loop polls `KEY`).
3. The `KEY` wakeup from deep sleep (`ext0` on `GPIO18`) is inactive on the USB-only firmware.
4. The selected view stays in RTC memory, so each scan cycle redraws the same view.

To render a single view by hand, run `render_display_preview <out.bmp> [mode 0..5] [low]` (source: `tools/render_display_preview.cpp`). The scene list for all previews is `PREVIEW_SCENES` in `tools/preview_scenes.h`.

## Power Management

The firmware runs on USB power only and does not enter deep sleep. After the start, `loop()` runs without end: it serves the USB serial console and the BLE console, reads the `BOOT` and `KEY` buttons and feeds the 60 s task watchdog. A scan cycle (BLE scan for 4 s, sensor read, redraw, hourly SD write) starts every 10 s (`PowerConfig::USB_SLEEP_INTERVAL_S`). While a BLE central stays connected, the loop delays a due scan for up to 15 s (`PowerManager::consoleListenGrace`) so that a console command can finish. The `config.ini` keys `wake_interval_s` and `night_wake_interval_s` apply to battery power only and have no effect now; the battery alert and the battery protection are inactive. The key `temp_unit` (`C` or `F`, default `C`) selects the temperature unit of the tiles, the dew point line, the 24-hour record line and the console command `STATUS`; the MicroSD files, the limits and the alerts stay in Celsius. The reflective LCD keeps the image without power. RTC memory keeps the sensor registry and the view mode across a soft restart only; a power-on starts empty (a MicroSD checkpoint restores part of the state). Hold `BOOT` while you connect `PWR` or USB to flash (see above).

## Build, Test, Preview, and Flash Commands

### 1. Generate Display Preview Image

```bash
./scripts/generate-display-preview.sh
```
Renders bit-exact 400×300 previews of the monochrome RLCD screen into `docs/`: `display_preview_dashboard.png` (also `display_preview.png`), `display_preview_stats.png`, `display_preview_diagnostics.png`, `display_preview_low_battery.png`, and `display_preview_quiet_hours.png`.

### 2. Run Host Unit Tests

```bash
c++ -std=c++17 -Wall -Wextra -Werror tests/test_firmware_logic.cpp -o test_runner && ./test_runner && rm -f test_runner
```

### 3. Compile Firmware with `arduino-cli`

```bash
arduino-cli compile rlcd_panel
```

### 4. Back Up Current / Factory Flash Before Flashing

```bash
./scripts/backup-firmware.sh
```

### 5. Flash Firmware to Board (with Pre-Flash Preview)

```bash
./scripts/flash-firmware.sh
```

## Audio Alerts

The onboard `ES8311` DAC and speaker play a short chime when a sensor crosses a limit: a freezer alert below 0 °C (three beeps) and a mold risk alert above 70 %RH (two rising notes). A sensor dropout alert plays one low 440 Hz note when a known SwitchBot or BTHome sensor sends no packet for 30 min. A charge complete alert plays two falling notes once when the cell reaches 100 % on USB power; it releases below 95 %. A chime sounds once when the alert switches on. The key `chime_alert_mask` selects the chimes (bit 4 is charge complete, bit 5 is the ventilation advice, bit 6 is the low battery of an external sensor, bit 7 is the heat alert). The key `heat_alert_limit_c` (0 is off, else 27 to 45) starts the heat alert, when the feels-like temperature of a tile in `climate_alert_tiles` reaches the limit; the chime is two short high notes and the alert releases 2 °C below the limit. The key `outdoor_slot` (1 to 3) selects the outdoor sensor: when the onboard humidity is above `mold_alert_limit_rh` and the outdoor air holds at least 2.0 g/m³ less water, the dashboard shows the banner `VENTILATE` and a chime sounds once. The alerts release at 1 °C and 67 %RH. Press `BOOT` during the 3 s window after a wakeup to mute the chime and clear snooze (unmuting via `BOOT` is disabled; use the console `MUTE 0` to unmute). In the diagnostics view the press fires on release, because a long press starts the loopback test. The window opens after a `KEY` wakeup or a power-on, not after a timer wakeup. The mute flag defaults to muted (`true`) on power-on or flash, stays in RTC memory, and resets with it. Quiet hours from 22:00 to 07:00 local RTC time suppress the chime. The alert state stays tracked, so an alert does not chime when the window ends. A `Q` badge in the header shows active quiet hours. Without a valid RTC time the chime sounds. The power amplifier (`GPIO46`) is off outside playback. The code is in `rlcd_panel/audio_alert.h`.

## Settings from the MicroSD Card

Put an optional `config.ini` in the root of the MicroSD card. The board reads it on power-on and on a `KEY` wakeup. Timer wakeups use the stored copy. The diagnostics view shows `CONFIG: SD` or `CONFIG: DEFAULT`.

Check a `config.ini` on the host before you copy it to the card: `./scripts/check-config.sh <file>`. The script builds `tools/check_config.cpp` and runs the firmware parser. It prints the accepted values, then `REJECTED line=<N> key=<key> reason=<UNKNOWN_KEY|BAD_VALUE|DUPLICATE_MAC>` for each of the first four rejected lines and `REJECTED count=<N>`. The exit code is `0` for no rejected line, `1` for rejected lines and `2` for a missing file or a file above 8192 bytes. The sample file is `tools/sample_config.ini`. The commented template [`docs/config.example.ini`](docs/config.example.ini) lists each key with its default value and its range. A host test keeps it in sync with the parser.

```ini
# Lines with # or ; are comments
temp_offset_c=-1.9
usb_temp_offset_c=0.0
rh_offset_pct=0.0
rh_gain=1.0
slot1_temp_offset_c=0.0
slot2_temp_offset_c=0.0
slot3_temp_offset_c=0.0
slot4_temp_offset_c=0.0
slot5_temp_offset_c=0.0
slot1_rh_offset_pct=0.0
slot2_rh_offset_pct=0.0
slot3_rh_offset_pct=0.0
slot4_rh_offset_pct=0.0
slot5_rh_offset_pct=0.0
slot1_rh_gain=1.0
slot2_rh_gain=1.0
slot3_rh_gain=1.0
slot4_rh_gain=1.0
slot5_rh_gain=1.0
freeze_alert_limit_c=0.0
mold_alert_limit_rh=70
chime_volume_pct=0
quiet_hours_start_hour=22
quiet_hours_end_hour=7
mic_spl_offset_db=0.0
log_retention_months=0
noise_alert_limit_db=0
chime_alert_mask=255
ntp_sync_interval_h=24
wake_interval_s=60
# Minutes without a packet until a sensor is stale (5 to 240)
sensor_stale_min=30
# 1 shows light text on a dark background (0 or 1)
display_invert=0
# Millivolts added to the cell voltage before each battery limit (-300 to 300)
battery_offset_mv=0
slot_release_h=0
# Seconds between two scans on battery power in the quiet hours (60 to 1800, 0 uses wake_interval_s)
night_wake_interval_s=0
# Temperature unit on the screen and in STATUS: C or F (the card files, limits and alerts stay in Celsius)
temp_unit=C
# Hours until the chime of an alert that stays active sounds again: 0 is off, 0 to 24 (mute, quiet hours and a cleared chime_alert_mask bit skip the reminder; ALERT_CHARGE_FULL never repeats)
chime_repeat_h=0
# Feels-like temperature in C at which the heat alert starts: 0 is off, else 27 to 45 (releases 2 C below)
heat_alert_limit_c=0
# Humidity in %RH at or below which a tile shows the dry air badge D: 0 is off, else 20 to 45 (releases 3 %RH above, no chime)
dry_alert_limit_rh=0
# Temperature factor of the outer wall in percent for the WALL text of the stats view. Range 50 to 95. 0 is off.
wall_frsi_pct=0
# BLE telemetry of the four climate tiles after each scan: 0 is off, 1 is on (a low battery alert and the empty battery protection skip it)
ble_broadcast_enabled=0
# New sensors: 1 gives the first free slot to each new MAC, 0 lets only a slot with a fixed MAC (slotN_mac) take a reading
slot_auto_assign=1
# Tiles of the freezer and mold alerts: bit 0 onboard, bits 1 to 5 slots 1 to 5 (0 to 63)
climate_alert_tiles=63
outdoor_slot=0
sensor_battery_limit_pct=10
# Optional sensor names: 1 to 12 characters of A-Z, 0-9, space and -
# onboard_name=BUERO
# slot1_name=WOHNZIMMER
# slot2_name=GARTEN
# slot3_name=KELLER
```

A value that is missing, malformed, or outside its range keeps the default. The file limit is 8192 bytes. Use LF or CRLF line ends. Equal start and end hours switch the quiet hours off. Wi-Fi credentials never come from the card. The `slotN_*` offsets and `slotN_name` names belong to the slot position, not to the sensor. A name replaces the tile title and the `S1` to `S3` label in the stats view; a name with a lowercase letter, another symbol or more than 12 characters is rejected. The ranges are in `FEATURES.md`.

### BLE console

With `ble_console=1` or `ble_console=2`, the board starts a BLE service with the Nordic UART layout while it runs on USB power and stays awake. Service UUID: `6E400001-B5A3-F393-E0A9-E50E24DCCA9E`. Write console lines to the RX characteristic `6E400002-B5A3-F393-E0A9-E50E24DCCA9E`. Subscribe to the TX characteristic `6E400003-B5A3-F393-E0A9-E50E24DCCA9E` for the reply. The reply has the same bytes as on USB serial, in notifications of `MTU - 3` bytes. The key is 0 (off) by default. On battery power the board never advertises the service.

With value 1, only the read commands run; `SET` gives `ERR READ_ONLY`. With value 2, `SET`, `TIME SET` and `RTC TRIM` also run. `DUMP` and `SCAN` give `ERR NOT_OVER_BLE` at each level. Only one central connects; the board disconnects a second one. A USB `SCAN` stops the BLE stack, so it drops a connected central; the central reconnects. Level 1 allows every command except `SET`, `TIME SET`, `DUMP` and `SCAN`; `BEEP` and `PATTERN` run. The GATT characteristics need no pairing or bonding: any device in range can connect on USB power, so keep `ble_console=0` in untrusted places and use 2 only for a short setup.

### BLE telemetry broadcast

With `ble_broadcast_enabled=1`, each scan cycle advertises the four climate tiles after each scan. The advertisement is non-connectable, lasts 1500 ms on battery power (750 ms for each of the 2 pages) and 2000 ms on USB power (interval 20 ms) and stops before the next loop pass. A low battery alert and the empty battery protection skip it. The key is 0 by default.

The Manufacturer Data field has 20 bytes: the company ID `0xFFFF` (`FF FF`) and an 18-byte payload. With the 3-byte flags field and the 2-byte AD header, the advertising data has 25 of 31 bytes.

| Byte | Content |
| ---- | ------- |
| 0 | Format version (1) |
| 1 | Sequence number (wake cycle counter, wraps 255 to 0) |
| 2 | Cell percentage (255 is unknown) |
| 3 | Active alert mask |
| 4 | Valid tile mask (bit 0 onboard, bits 1 to 3 slots 1 to 3) |
| 5 to 16 | Four tiles: temperature (`int16`, 0.01 C, little-endian), humidity (`uint8`, 0.5 %RH) |
| 17 | CRC-8 (`0x31`, initial value `0xFF`) over bytes 0 to 16 |

An empty or stale tile has its bit cleared and zero bytes. The temperature stays in Celsius. Only a wake cycle with a scan broadcasts. The frame has no encryption and no authentication: the CRC-8 detects a transmission error only. Anyone in radio range can read or forge it, so enable the key only where this is acceptable. `tests/fixtures/ble_telemetry_vectors.txt` holds the shared hex vectors.

## MicroSD Noise Logging

The firmware appends one CSV record per hour to `/climate_v5_YYYYMM.csv` on the MicroSD card. The file has 27 columns: the climate columns of the onboard sensor and the slots 1 to 5 (an empty or stale slot gives empty fields) plus `noise_rms`, `noise_db`, `noise_band`, `noise_events` (loud transients in the 5 s window), `noise_l10` and `noise_l90` (levels in dB that 10 % and 90 % of the 100 ms blocks exceed). The wake cycle that writes the record runs one 5 s noise window first, also after a timer wakeup. With a low battery alert, or if the window fails, the six noise fields stay empty. The old `climate_YYYYMM.csv` (15 columns), `climate_v2_YYYYMM.csv` (18 columns), `climate_v3_YYYYMM.csv` (19 columns) and `climate_v4_YYYYMM.csv` (21 columns) files stay unchanged. The diagnostics view shows `EVENTS: N` and `L10/L90: NN/NN DBA` for the last noise window. `log_retention_months` in `config.ini` deletes monthly files older than the set number of months after each hourly write (`0` keeps all files). The diagnostics view shows `SD FREE: NNN MB`. At the first hourly write after local midnight the firmware appends one summary row to `/sdcard/daily_v4_YYYY.csv` (48 columns: min, max and mean of each of the six sensors, `noise_min_db`, `noise_max_db`, `noise_peak_db`, `noise_peak_hour`, `noise_events_sum` and `mold_h_0` to `mold_h_5`, the hours of each sensor above `mold_alert_limit_rh`). A day without a valid noise reading gives empty noise fields. The old `daily_v1_YYYY.csv` (27 columns), `daily_v2_YYYY.csv` (30 columns) and `daily_v3_YYYY.csv` (42 columns) files stay unchanged. `LIST`, `DUMP`, `scripts/dump-logs.sh` and the retention accept all names. The code is in `rlcd_panel/sd_logger.h`.

On USB power the board answers console commands while it is awake. `./scripts/dump-logs.sh --history [port]` sends `HISTORY`, checks the CRC-32 and writes the last 24 hours of all sensors to `sd_logs/history_<host time>.csv` (columns `sensor,age_h,temp_c,rh_pct,noise_db`; sensor `0` is the onboard sensor, `age_h` `0` is the newest sample; a missing sample gives an empty field). The command reads the RTC copy only, so it needs no MicroSD card. The code is in `rlcd_panel/serial_console.h`.

The console command `EVENTS` sends the event ring from the RTC copy as `BEGIN EVENTS`, the header `time,event,detail`, one row for each event (oldest first, the same rows as `events_v1_YYYY.csv`; a ring with lost events starts with an `EVENTS_DROPPED` row of the current time) and a `CRC32` line. It needs no MicroSD card and keeps the ring. `./scripts/dump-logs.sh --events [port]` checks the CRC-32 and prints the rows.

The console command `SCAN` runs one 4 s BLE scan and lists each nearby sensor of the formats `WOIO`, `METER`, `BTHOME` and `ATC`: `BEGIN SCAN`, the header `mac,format,rssi,slot,temp_c,rh_pct,battery_pct`, one row for each MAC (up to 16, the strongest RSSI wins, `slot` is `1` to `3` or `-`), a row `DROPPED,<N>` when more MAC addresses answered, and a `CRC32` line. The registry and the fixed MAC slots stay unchanged, so the user finds the MAC of a new sensor for a `slotN_mac` entry. `SCAN` with an argument gives `ERR BAD_ARG`.

The console command `SCREEN` sends the 15,000 bytes of the last rendered frame (`BEGIN screen.bin 15000`, the bytes, a `CRC32` line). It gives `ERR NO_FRAME` before the first render and `ERR NOT_OVER_BLE` on the BLE console; it needs no card and does not flush the panel. The macOS app shows the frame in the panel view (USB link only).

The console command `SALT N` (`N` is `0` for the onboard sensor or `1` to `5` for a slot) checks the humidity of one sensor against saturated sodium chloride. Put the sensor in a closed box with saturated salt for 6 hours at least. The reply is `SALT <name> hours=<n> rh_mean=<x> rh_span=<x> temp_mean=<x> reference=<x>`, the line `<key>=<value>` (the active humidity offset plus the reference minus the mean, clamped to the key range) and the `CRC32` line. Fewer than 6 hourly samples give `SKIP <name> hours=<n>`, a humidity span above 1.0 %RH gives `UNSTABLE <name> span=<x>`, and a mean temperature outside 10 to 35 C gives `ERR BAD_TEMP`. The command reads the RTC copy only, runs on USB power only and does not write the card. The macOS companion has a salt check section in the calibration assistant.

The console command `SALT N MGCL2` gives the same checks and the same reply with the reference of saturated magnesium chloride (10 C 33.5 %RH to 35 C 32.1 %RH) and no proposal line. Any other salt name gives `ERR BAD_ARG`. The keys `rh_gain` and `slot1_rh_gain` to `slot5_rh_gain` (0.90 to 1.10, default 1.00, steps of 0.002) correct a slope error: the firmware calculates `rh = raw * gain + offset`, clamped to 0 to 100 %RH, before it stores a reading. Check one sensor with `SALT N` (NaCl, about 75 %RH) and with `SALT N MGCL2` (about 33 %RH). The calibration assistant calculates the raw means from the active gain and offset, then the new gain and offset from the two points, and applies them through `ConfigBatch`. A gain outside 0.90 to 1.10 gives an error text and no `SET`.

The console command `PATTERN N` (`N` is `0`, `1` or `2`) shows a test pattern: `0` all pixels black, `1` a 1-pixel checkerboard, `2` a 1-pixel border with a cross from corner to corner. The panel gets the pattern without `display_invert`; the reply is `OK PATTERN <N>`, and the next wake cycle renders the normal view again. Another value gives `ERR BAD_ARG`. It needs no MicroSD card. The code is in `rlcd_panel/st7305_framebuffer.h` (`fillPattern`).

The console command `VERSION` shows the build identity: `VERSION fw=<version> git=<hash> core=3.3.12 state=<STATE_VERSION> built=<YYYY-MM-DDTHH:MM:SS>`, then a `CRC32` line. `./scripts/flash-firmware.sh` sets the short Git hash (`-dirty` for uncommitted changes); a build without it, for example in CI, shows `git=unknown`. The command reads constants only, so it needs no MicroSD card. The code is in `rlcd_panel/firmware_version.h` and `rlcd_panel/serial_console.h`.

The console command `SET <key>=<value>` changes one key of `/sdcard/config.ini` (for example `SET wake_interval_s=120`; line limit 40 bytes). The key must be a `config.ini` key and the value must pass the parser rules, else the reply is `ERR BAD_KEY` or `ERR BAD_VALUE`. The command replaces the last line of the key or appends a line, keeps each other line and comment, writes `config.tmp`, removes the old file and renames the new file. The reply is `OK SET <key>`, `ERR TOO_LARGE` (result above 8192 bytes), `ERR NO_CARD` or `ERR WRITE_FAILED`. The new settings apply at once. The code is in `rlcd_panel/serial_console.h` and `rlcd_panel/device_config.h`.

The console command `STATUS` shows the line `RESET reason=<TEXT> abnormal=<N>` before the `POWER` line. The reason is `POWERON`, `EXT`, `SW`, `PANIC`, `INT_WDT`, `TASK_WDT`, `WDT`, `DEEPSLEEP`, `BROWNOUT`, `SDIO` or `UNKNOWN`. A reset by `PANIC`, `INT_WDT`, `TASK_WDT`, `WDT` or `BROWNOUT` is abnormal. NVS (namespace `rlcd`, key `abn_resets`) counts these resets up to 65535. NVS is written only after an abnormal reset, so a deep sleep wakeup causes no flash write. The line shows `abnormal=--` when NVS is unreadable.

The console command `STATUS` also shows the line `SHTC3 nack=<N> short=<N> crc=<N> run=<N> retried=<N>` before the `POWER` line (`retried` counts the retries after a soft reset). It counts the failed reads of the onboard `SHTC3` by cause: `nack` (no acknowledgement on the I²C bus), `short` (fewer than 6 bytes) and `crc` (a CRC-8 error in the frame). Each counter stops at 65535. `run` counts the failures in a row and returns to 0 after a good read. The counters live in RTC memory and restart at 0 after a power-on. The diagnostics view shows `SHTC3 ERR: <N>` (the sum of the three counters). The text is inverted while `run` is 3 or more: check the sensor and the bus then.

The console command `STATUS` also shows the line `BLE rejected=<N> last=<MAC|--> woio=<N> meter=<N> bthome=<N> atc=<N> thermopro=<N> unassigned=<N>` before the `POWER` line. `unassigned` counts the packets of a new MAC that `slot_auto_assign=0` blocked. It counts the decoded packets of the current scan that the registry rejected: no slot was free, or each free slot has a fixed MAC (`slotN_mac`) of a different sensor. `last` is the MAC of the last rejected packet (`--` without a rejected packet). The four counters give the packet format (`woio` for SwitchBot Manufacturer Data, `meter` for Meter Service Data, `bthome`, `atc`). Each counter stops at 65535. The counters restart at each scan and the RTC memory does not store them. Thus a wrong `slotN_mac` entry or a fourth sensor shows here.

The console command `STATUS` also shows the line `RECEPTION s1=<N>/<M> s2=<N>/<M> s3=<N>/<M> s4=<N>/<M> s5=<N>/<M>` after the `BLE` line. `<N>` is the number of scans with a packet among the last `<M>` scans (`<M>` up to 24); `--` marks an empty slot. A weak sensor at the edge of the range shows a low rate. The macOS app marks a rate below 50 % with a warning symbol. The values live in the RTC memory and a power-on clears them. The diagnostics view also shows a sensor health table: one row for each slot with RSSI, battery, age, reception rate, one verdict (`EMPTY`, `STALE`, `BATTERY`, `WEAK_SIGNAL` or `GOOD`) and one advice text. The table uses the `STATUS` reply of the refresh button and the `sensor_battery_limit_pct` of the last `CONFIG` reply.

The console command `STATUS` also shows the line `RUNTIME h=<N|--> samples=<N> cycles=<N.N|--> scan_saved_ms=<N>` after the `POWER` line and before the `CRC32` line. `h` is the remaining runtime in whole hours, as the diagnostics view calculates it. It is `--` on USB power, without a battery, with fewer than 6 samples, and with a flat or rising curve. `samples` is the number of hourly battery samples in RTC memory. `cycles` is the charge cycle count (`--` when NVS is unreadable). `scan_saved_ms` is the scan time that the last early stop saved. The line reads the RTC copy and the NVS total only and changes no state. The console runs on USB power only, and the estimate is invalid on USB power. Thus `h` shows `--` in practice; `samples`, `cycles` and `scan_saved_ms` stay useful.

The console command `STATUS` also shows the line `AWAKE last_ms=<N|--> avg_ms=<N|--> max_ms=<N|--> samples=<N>` after the `RUNTIME` line and before the `CRC32` line. The wake cycle measures `millis()` just before the deep sleep. Only a timer wakeup on battery power adds a sample. A power-on, a `KEY` wakeup and a cycle on USB power add none. `last_ms` is the last value, `max_ms` the maximum and `avg_ms` the mean of the last 24 samples (32 ms steps). Each value saturates at 65535 ms. All fields show `--` while `samples` is 0. From 8 samples the runtime estimate uses `avg_ms` instead of the constant 10 s awake time.

The console command `CALIB N` separates the hours on USB power from the hours on battery power for the onboard sensor, because the PCB is warmer on USB power. With 3 or more battery hours the proposal `temp_offset_c` uses the battery hours only. After the onboard `SENSOR` line the reply shows `USB hours=<n> bat_hours=<n> usb_temp_offset=<x> usb_temp_diff=<x|-->`. With 3 or more USB hours and 3 or more battery hours it also proposes `usb_temp_offset_c=<x>` (the active value minus `usb_temp_diff`, clamped to -5.0 to 0.0 C). The mask of the USB hours lives in RTC memory and restarts at 0 after a power-on. The companion app shows the line and the proposal in the calibration assistant.

A timer wakeup skips the panel start and the flush, when the frame equals the last flushed frame (CRC-32 after `display_invert`) and the view did not change. The reflective panel keeps its image without power. A power-on, a `KEY` wakeup, a view change, the console command `PATTERN` and each 61st cycle in a row flush. The CRC-32 and the skip counter (5 bytes) stay in RTC memory. The code is in `rlcd_panel/frame_refresh.h`.

The firmware keeps the last 32 events (alert edges, config loads, NTP results, low battery alert, empty protection, resets, sensor slot changes and each successful console `SET` with its key index and transport, and each change of the MicroSD card status to a fault or back to `OK`) in the RTC memory. The hourly write appends them to `/sdcard/events_v1_YYYY.csv` (columns `time,event,detail`) and clears the ring. A lost event adds the row `EVENTS_DROPPED,<N>`. `LIST`, `DUMP events_v1_YYYY.csv` and `./scripts/dump-logs.sh` handle the file, and the retention counts it as December of its year. The code is in `rlcd_panel/sd_logger.h`.

## Ambient Noise Monitor

The onboard `ES7210` ADC and the dual microphone array measure the ambient noise level. The diagnostics view (third `KEY` view) shows `QUIET`, `MODERATE` or `LOUD` and the level in dBFS. The firmware measures a 5 s window after a `KEY` wakeup or a power-on, only while this view is on screen. A timer wakeup measures only when the hourly CSV record is due (see "MicroSD Noise Logging"); otherwise the microphones stay off. The levels are relative to full scale, not calibrated sound pressure levels. The code is in `rlcd_panel/es7210_mic.h`.

### Microphone Self-Test

The same 5 s window checks each microphone. The diagnostics view shows `MIC1: OK MIC2: OK` or the fault of a channel: `SILENT` (all samples zero), `STUCK` (constant signal), `DC` (offset above 12.5 % of full scale) or `CLIP` (full scale peaks). A level difference of more than 10 dB adds ` IMB <n> DB`. With one failed channel the noise level comes from the working microphone. If both channels fail, the view shows `NOISE: --` and no noise band, and the CSV noise fields stay empty. The limits are not verified on hardware.

### Speaker to Microphone Loopback Test

A `BOOT` long press (2 s) in the diagnostics view plays a 1 kHz tone for 500 ms at the chime volume and records it with the `ES7210` microphones. The view then shows `AUDIO LOOP: PASS <dB>` (tone level in dBFS) or `AUDIO LOOP: FAIL`. A short `BOOT` press mutes an unmuted board (unmuting via `BOOT` is disabled). The test is skipped while muted, during quiet hours and with chime volume `0` (`AUDIO LOOP: SKIP ...`). The amplifier and both codecs are off after each test. The limits (-60 dBFS, 50 % tone share) are not verified on hardware and do not follow the chime volume: a very low volume can fail the test. The code is in `rlcd_panel/audio_loopback.h`.

## Time Synchronization (optional)

The firmware can set the `PCF85063A` clock over Wi-Fi and NTP once per day. Copy `rlcd_panel/wifi_config.example.h` to `rlcd_panel/wifi_config.h` and enter your SSID and password. Git ignores this file. The default time zone is CET/CEST. Without the file, the radio stays off and the clock keeps its time. If the network fails, the firmware keeps the RTC unchanged and retries with a growing delay (15 min to 6 h). The radio switches off right after each attempt. The code is in `rlcd_panel/ntp_sync.h`.

## macOS Companion App

The Swift package `macos/RlcdCompanion` holds a SwiftUI menu bar app for macOS 14 and later. Run it with `swift run -c release` in `macos/RlcdCompanion`. The package has no `Info.plist`, so macOS grants Bluetooth access to the host terminal; a signed app bundle needs the key `NSBluetoothAlwaysUsageDescription`. The menu bar shows the onboard temperature. The window shows the four tiles, the cell percentage, the active alerts and the age of the last frame.

The toggle `Open at login` starts the app at login (`SMAppService.mainApp`). The default is off. If macOS needs an approval, the button `Open Login Items settings` opens System Settings. A run with `swift run` has no app bundle, so the toggle is not available; use `./scripts/build-app.sh`.

The app scans passively for the telemetry frame (set `ble_broadcast_enabled=1`; format in `rlcd_panel/ble_telemetry.h`). It rejects a frame with a bad CRC-8, a wrong company ID, an unknown format version or a wrong length.

The console section connects only after you press "Connect console" (the scan alone never connects) and then reads `STATUS`, `HISTORY`, `WEEK`, `EVENTS` and `CONFIG` when you press the read button, checks the `CRC32` line of each reply and draws the 24-hour temperature and humidity charts. It connects to the Nordic UART service `6E400001-B5A3-F393-E0A9-E50E24DCCA9E` of the panel, or opens the first `/dev/cu.usbmodem*` port at 115200 baud (select "USB serial"). The `SET` control works with `ble_console=2` or on the USB serial link. The `SET` control rejects a value with white space, so it cannot set a sensor name with a space; the `STATUS` temperatures use the unit `temp_unit` from the `CONFIG` reply, and the charts always use Celsius. The app sends no command on its own and stores nothing on the panel. The BLE bridge itself is a separate roadmap item: the BLE console path is not verified against the firmware or on hardware.

The window lists each panel in range with its name, RSSI and the age of the last packet. The `Pin` button pins one panel by its `CBPeripheral.identifier` UUID (`PanelPin`, stored in `UserDefaults`). With a pin, the app shows only the frames of this panel and connects the console only to it. `Forget panel` clears the pin. `LinkWatchdog` ends a connection attempt after 10 s without `Console connected`, a BLE write after 5 s without a write response and a command after 10 s without a reply chunk. Each failure shows a fixed reason text, closes the link and drops the command queue.

The window has a config editor. It shows the keys of `config.ini` in the groups climate, alerts, power, sensors and BLE, with the unit and a short description. It marks each changed key and checks each value with the rules of the firmware. The button "Review changes" shows each change as `key: old -> new`. "Apply" sends one `SET` for each changed key in a fixed order, stops at the first `ERR` reply and reads `CONFIG` at the end. Apply needs the USB serial link or `ble_console=2`. Clear a fixed MAC with an empty value.

The diagnostics group shows the hardware metrics of the panel: the `SHTC3` read failures (red at 3 failures in a row), the rejected BLE packets by format, the last reset reason (red `ABNORMAL` badge for `PANIC`, `INT_WDT`, `TASK_WDT`, `WDT` and `BROWNOUT`), the battery runtime estimate and the awake time, and the firmware identity from `VERSION`. The button "Refresh STATUS and VERSION" reads them. A line that an older firmware does not send shows `not reported by this firmware`.

The scanner section sends `SCAN` on the USB serial link only (the firmware replies `ERR NOT_OVER_BLE` on BLE) and allows 10 s for the reply. It lists each sensor in range with format, RSSI, temperature, humidity, battery and slot, strongest RSSI first. The `Assign` menu sets `slot<N>_mac` of one sensor through `SET` (USB, or BLE with `ble_console=2`) and warns when another slot holds the MAC. `Clear slot` sends `SET slot<N>_mac=` with an empty value.

The `Repeat (15 s)` toggle of the scanner section sends `SCAN` every 15 s on the USB serial link. For each MAC it shows the minimum, mean and maximum of the last 10 RSSI values and the count of scans without the MAC. The repeat stops when you turn it off, close the view, the link drops, a `SCAN` gives `ERR`, or after 10 minutes. It never starts over BLE.

The archive group has a button `Show climate charts`. It reads the monthly `climate_v2` to `climate_v5` files of the chosen folder (local files only, no console command), lets you select the month, and shows for each sensor the hourly temperature and humidity and one chart with `noise_db`, `noise_l10` and `noise_l90`. When two files hold the same hour, the newer format wins. `ClimateLog` in `macos/RlcdCompanion/Sources/RlcdProtocol/ClimateLog.swift` parses the files.

Run the tests with `swift test` in `macos/RlcdCompanion`. They read `tests/fixtures/ble_telemetry_vectors.txt`. CI runs them on `macos-latest`.
