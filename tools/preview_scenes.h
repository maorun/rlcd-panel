#pragma once

#include <math.h>
#include <stdint.h>
#include <string.h>

#include "../rlcd_panel/battery_monitor.h"
#include "../rlcd_panel/button_handler.h"
#include "../rlcd_panel/dashboard_view.h"
#include "../rlcd_panel/device_config.h"
#include "../rlcd_panel/shtc3_sensor.h"
#include "../rlcd_panel/st7305_framebuffer.h"
#include "../rlcd_panel/switchbot_ble.h"

namespace rlcd_panel {
namespace preview {

// One preview image: a display mode, optionally with the low battery alert banner or the quiet
// hours marker.
struct PreviewScene {
  const char* file_name; // file name inside docs/
  DisplayMode mode;
  bool low_battery;
  bool quiet_hours;
  bool long_runtime = false; // slow discharge: the runtime line shows days
  bool battery_empty = false; // empty battery protection: full-screen warning
  bool ventilate = false;     // ventilation advice: banner in the dashboard header
  bool invert = false;        // config.ini display_invert=1: light text on a dark background
  uint8_t tiles = 0;          // dashboard tile count 1 to 6 (onboard + slots); 0 is the classic sample with 3 slots, which is the 4-tile layout (display_preview_dashboard)
  uint8_t stats_page = 0;     // stats view page 0 or 1 (page 1 shows slots 4 and 5)
  bool dry = false;           // dry air: the onboard tile and slot 1 show the "D" badge
  bool muted = false;         // mute flag: the header shows the "M" badge
  bool window = false;        // open window: the onboard tile and slot 1 show the "W" badge
  bool wall = false;          // cold outer wall: the onboard tile and slot 1 show the "C" badge
  bool identify = false;      // console command IDENTIFY: white text on black ("RLCD 3F2A", version, transport)
  bool weak = false;          // weak BLE signal: slot 1 shows the "R" badge
  bool drift = false;         // sensor drift: the onboard tile and slot 1 show the "S" badge
  bool heat = false;          // heat: the onboard tile and slot 1 show the "H" badge
  bool stuck = false;         // frozen reading: the onboard tile and slot 1 show the "F" badge
  bool calib_due = false;     // calibration due: the onboard tile and slot 1 show the "A" badge
};

constexpr uint8_t PREVIEW_SCENE_COUNT = 26;

constexpr PreviewScene PREVIEW_SCENES[PREVIEW_SCENE_COUNT] = {
    {"display_preview_dashboard", DisplayMode::DASHBOARD, false, false},
    {"display_preview_stats", DisplayMode::SENSOR_STATS, false, false},
    {"display_preview_stats2", DisplayMode::SENSOR_STATS, false, false, false, false, false, false, 6, 1},
    {"display_preview_diagnostics", DisplayMode::SYSTEM_DIAGNOSTICS, false, false},
    {"display_preview_runtime", DisplayMode::SYSTEM_DIAGNOSTICS, false, false, true},
    {"display_preview_spectrum", DisplayMode::AUDIO_SPECTRUM, false, false},
    {"display_preview_chart", DisplayMode::CLIMATE_CHART, false, false},
    {"display_preview_chart_week", DisplayMode::WEEK_CHART, false, false},
    {"display_preview_low_battery", DisplayMode::DASHBOARD, true, false},
    {"display_preview_quiet_hours", DisplayMode::DASHBOARD, false, true},
    {"display_preview_battery_empty", DisplayMode::DASHBOARD, false, false, false, true},
    {"display_preview_ventilate", DisplayMode::DASHBOARD, false, false, false, false, true},
    {"display_preview_dry", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, true},
    {"display_preview_inverted", DisplayMode::DASHBOARD, false, false, false, false, false, true},
    {"display_preview_tiles1", DisplayMode::DASHBOARD, false, false, false, false, false, false, 1},
    {"display_preview_tiles2", DisplayMode::DASHBOARD, false, false, false, false, false, false, 2},
    {"display_preview_tiles6", DisplayMode::DASHBOARD, false, false, false, false, false, false, 6},
    {"display_preview_muted", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, true},
    {"display_preview_window", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, true, false, true},
    {"display_preview_wall", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, true},
    {"display_preview_identify", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, true},
    {"display_preview_weak_signal", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, false, true},
    {"display_preview_drift", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, false, false, true},
    {"display_preview_heat", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, false, false, false, true},
    {"display_preview_stuck", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, false, false, false, false, true},
    {"display_preview_calib_due", DisplayMode::DASHBOARD, false, false, false, false, false, false, 0, 0, false, false, false, false, false, false, false, false, false, true},
};

// Renders one mode with the fixed sample data used for all documentation previews.
inline void renderScene(
    St7305Framebuffer& fb, DisplayMode mode, bool low_battery, bool quiet_hours = false,
    bool long_runtime = false, bool battery_empty = false, bool ventilate = false,
    bool invert = false, uint8_t tiles = 0, uint8_t stats_page = 0, bool dry = false,
    bool muted = false, bool window = false, bool wall = false, bool identify = false, bool weak = false,
    bool drift = false, bool heat = false, bool stuck = false, bool calib_due = false) {
  if (identify) {
    DashboardView::renderIdentify(fb, 0x3F2A, "1.0.0", "USB");
    return;
  }
  Shtc3Reading onboard;
  onboard.valid = true;
  onboard.temperature_c = 21.8f;
  onboard.humidity_pct = ventilate ? 74.0f : (dry ? 28.0f : 48.0f); // the advice needs humid indoor air, the dry badge dry air

  SwitchBotReading slots[MAX_SWITCHBOT_SENSORS];
  // Sensor 1: Living room / Balkon
  slots[0].valid = true;
  slots[0].temperature_c = 19.4f;
  slots[0].humidity_pct = dry ? 31 : 54;
  slots[0].battery_pct = 95;
  slots[0].rssi = -58;
  slots[0].packet_count = 412;
  slots[0].mac[0] = 0xB0; slots[0].mac[1] = 0xE9; slots[0].mac[2] = 0xFE;
  slots[0].mac[3] = 0x12; slots[0].mac[4] = 0x34; slots[0].mac[5] = 0x56;

  // Sensor 2: Garden / Garten
  slots[1].valid = true;
  slots[1].temperature_c = 13.8f;
  slots[1].humidity_pct = 68;
  slots[1].battery_pct = 8; // at or below the default limit of 10 %: the tile shows BAT LOW
  slots[1].rssi = -71;
  slots[1].packet_count = 388;
  slots[1].mac[0] = 0xB0; slots[1].mac[1] = 0xE9; slots[1].mac[2] = 0xFE;
  slots[1].mac[3] = 0xAB; slots[1].mac[4] = 0xCD; slots[1].mac[5] = 0xEF;

  // Sensor 3: Cellar / Keller
  slots[2].valid = true;
  slots[2].temperature_c = 16.2f;
  slots[2].humidity_pct = 61;
  slots[2].battery_pct = 76;
  slots[2].rssi = -84;
  slots[2].packet_count = 97;
  slots[2].mac[0] = 0xB0; slots[2].mac[1] = 0xE9; slots[2].mac[2] = 0xFE;
  slots[2].mac[3] = 0x65; slots[2].mac[4] = 0x43; slots[2].mac[5] = 0x21;

  // Sensor 4: Garage / Garage
  slots[3].valid = true;
  slots[3].temperature_c = 11.6f;
  slots[3].humidity_pct = 57;
  slots[3].battery_pct = 88;
  slots[3].rssi = -77;
  slots[3].packet_count = 205;
  slots[3].mac[0] = 0xB0; slots[3].mac[1] = 0xE9; slots[3].mac[2] = 0xFE;
  slots[3].mac[3] = 0x44; slots[3].mac[4] = 0x55; slots[3].mac[5] = 0x66;

  // Sensor 5: Attic / Dachboden
  slots[4].valid = true;
  slots[4].temperature_c = 27.3f;
  slots[4].humidity_pct = 36;
  slots[4].battery_pct = 64;
  slots[4].rssi = -81;
  slots[4].packet_count = 151;
  slots[4].mac[0] = 0xB0; slots[4].mac[1] = 0xE9; slots[4].mac[2] = 0xFE;
  slots[4].mac[3] = 0x77; slots[4].mac[4] = 0x88; slots[4].mac[5] = 0x99;

  // Preview clock: slots 0 and 1 are fresh, slot 2 got its last packet 45 minutes ago (stale)
  const uint32_t now_ms = 10000000;
  slots[0].updated_ms = now_ms - 60000;
  slots[1].updated_ms = now_ms - 120000;
  slots[2].updated_ms = now_ms - 45 * 60 * 1000;
  slots[3].updated_ms = now_ms - 90000;
  slots[4].updated_ms = now_ms - 30000;

  // The classic sample has three slots (four tiles). A tile count N shows N - 1 slots; a slot
  // beyond that count has no reading, no name and no tile.
  const size_t live_slots = tiles == 0 ? 3 : static_cast<size_t>(tiles - 1);
  for (size_t i = live_slots; i < MAX_SWITCHBOT_SENSORS; ++i) {
    slots[i] = SwitchBotReading();
  }

  BatteryReading battery;
  battery.valid = true;
  battery.voltage_v = 3.92f;
  battery.percentage = 72;
  battery.usb_powered = false;
  if (low_battery) {
    battery.voltage_v = 3.38f;
    battery.percentage = 12;
    battery.low_battery = BatteryMonitor::updateLowBattery(battery, false);
  }

  if (battery_empty) {
    battery.voltage_v = 3.29f;
    battery.percentage = BatteryMonitor::voltageToPercent(battery.voltage_v);
    battery.empty_protection = BatteryMonitor::updateEmptyProtection(battery, false);
  }

  // Preview history: 24 hourly samples with a daily rhythm per sensor
  ClimateHistory history;
  const float base[ClimateHistory::SLOT_COUNT] = {45.0f, 58.0f, 72.0f, 40.0f, 52.0f, 38.0f};
  const float swing[ClimateHistory::SLOT_COUNT] = {4.0f, 9.0f, 14.0f, 1.0f, 6.0f, 8.0f};
  // Outdoor sensors swing below freezing, so the stats view shows negative records
  const float tbase[ClimateHistory::SLOT_COUNT] = {21.0f, 4.0f, -5.0f, 6.0f, 12.0f, 24.0f};
  const float tswing[ClimateHistory::SLOT_COUNT] = {1.5f, 6.0f, 10.0f, 0.0f, 3.0f, 5.0f};
  for (size_t s = 0; s < ClimateHistory::SLOT_COUNT; ++s) {
    for (int hour = 0; hour < 24; ++hour) {
      history.slots[s].pushPercent(base[s] + swing[s] * sinf(static_cast<float>(hour) * 0.2618f));
      history.temperatures[s].pushCelsius(
          tbase[s] + tswing[s] * sinf(static_cast<float>(hour - 6) * 0.2618f));
    }
  }

  // Preview week: 7 days of minimum and maximum per sensor. The stamp is Sunday 2026-11-15, so day 0 is
  // Saturday 14 November. Sensor 1 (the chart sensor) has one day without samples: a gap.
  WeekHistory week;
  {
    RtcTime today;
    today.valid = true;
    today.year = 2026;
    today.month = 11;
    today.day = 15;
    ClimateHistory day_history;
    for (size_t d = 0; d <= WeekHistory::DAYS; ++d) {
      // The first call only stamps 2026-11-08; each later call stores the day before its date.
      for (size_t s = 0; s < ClimateHistory::SLOT_COUNT; ++s) {
        day_history.slots[s].clear();
        day_history.temperatures[s].clear();
        const float phase = static_cast<float>(d) * 0.9f + static_cast<float>(s);
        for (int hour = 0; hour < 24; hour += 3) {
          if (s == 1 && d == 4) {
            continue; // a day without samples
          }
          day_history.slots[s].pushPercent(base[s] + swing[s] * sinf(static_cast<float>(hour) * 0.2618f + phase));
          day_history.temperatures[s].pushCelsius(
              tbase[s] + tswing[s] * sinf(static_cast<float>(hour - 6) * 0.2618f) + 1.5f * sinf(phase));
        }
      }
      today.day = static_cast<uint8_t>(8 + d);
      // Mold limit 60 %RH and dry limit 45 %RH, so the week chart shows the three sums (heat limit 27 C)
      week.advance(today, day_history, true, WeekHistory::ALL_SENSORS, 60, 45, 27);
    }
  }

  // Preview noise: 24 hourly levels, quiet at night and louder by day, with two hours without a reading
  NoiseHistory noise_history;
  for (int hour = 0; hour < 24; ++hour) {
    if (hour == 9 || hour == 10) {
      noise_history.pushInvalid();
      continue;
    }
    noise_history.push(NoiseHistory::encode(static_cast<int>(
        44.0f + 14.0f * sinf((static_cast<float>(hour) - 6.0f) * 0.2618f) + (hour % 3) * 2.0f)));
  }

  // Preview discharge: 12 hourly samples ending at the current voltage, 20 mV per hour
  // (36 H left) or 10 mV per hour (3 D left)
  BatteryHistory battery_history;
  const float step_v = long_runtime ? 0.01f : 0.02f;
  for (int hour = 11; hour >= 0; --hour) {
    battery_history.push(battery.voltage_v + step_v * static_cast<float>(hour));
  }

  SystemInfo info;
  info.runtime = battery_history.estimate(battery);
  info.free_heap_bytes = 214 * 1024;
  info.uptime_ms = 93784000; // 1 d 02:03:04
  // Calibrated microphone: floor RMS 100, offset 90 dB. RMS 650 is moderate, about 56 DBA.
  MicCalibration::fromFloor(100, MicCalibration::DEFAULT_SPL_OFFSET_DB, info.mic_cal);
  info.noise = NoiseClassifier::makeReading(NoiseBand::QUIET, 650, info.mic_cal);
  // Both microphones pass the self-test (MIC1: OK MIC2: OK)
  info.noise.mic.valid = true;
  info.noise.events = 4; // four loud transients in the last window
  info.noise.levels_valid = true;
  info.noise.l10_rms = 1000; // L10 60 DBA
  info.noise.l90_rms = 316;  // L90 50 DBA
  info.quiet_hours = quiet_hours;
  info.muted = muted;
  info.stats_page = stats_page;
  // Sample reception rates of the stats view: slot 1 24 of 24, slot 2 11 of 24 (inverted below 50 %), slot 3 only 5 scans ("RX --"),
  // slot 4 20 of 24, slot 5 24 of 24.
  ReceptionHistory reception;
  reception.restore(0, 0xFFFFFFu, 24);
  reception.restore(1, 0x0B5A5Au, 24); // 11 bits set
  reception.restore(2, 0x1Bu, 5);
  reception.restore(3, 0xFFFFF0u, 24);
  reception.restore(4, 0xFFFFFFu, 24);
  info.reception = &reception;
  info.chart_sensor = 1; // the climate chart view shows the garden sensor
  info.ventilate = ventilate;
  // Tile badges from the default limit (60 %RH): the humid sensor 2 shows the "V" badge.
  info.ventilate_tiles = VentilateLatch::update(0, onboard, slots, MAX_SWITCHBOT_SENSORS, now_ms, DeviceConfig::DEFAULT_VENTILATE_LIMIT_RH);
  // The dry air badge needs a limit; the default is off, so the scene uses 35 %RH.
  info.dry_tiles = DryLatch::update(0, onboard, slots, MAX_SWITCHBOT_SENSORS, now_ms, dry ? 35 : DeviceConfig::DEFAULT_DRY_ALERT_LIMIT_RH);
  if (window) {
    // The open window badge needs a drop: the first call sets the anchors, the second one sees a fall of 2.5 C in 10 minutes.
    WindowLatch::Anchors anchors;
    Shtc3Reading warm = onboard;
    warm.temperature_c += 2.5f;
    SwitchBotReading warm_slots[MAX_SWITCHBOT_SENSORS];
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      warm_slots[i] = slots[i];
      warm_slots[i].temperature_c += 2.5f;
      if (warm_slots[i].updated_ms != 0) {
        warm_slots[i].updated_ms -= 10UL * 60UL * 1000UL; // the packet is as old as the call
      }
    }
    WindowLatch::update(0, anchors, warm, warm_slots, MAX_SWITCHBOT_SENSORS, now_ms - 10UL * 60UL * 1000UL, 2.0f);
    info.window_tiles = WindowLatch::update(0, anchors, onboard, slots, MAX_SWITCHBOT_SENSORS, now_ms, 2.0f);
  }
  if (wall) {
    // The wall badge needs a mold limit and an outdoor slot: slot 2 (13.8 C, the garden) is outdoors, the wall factor is 70 %,
    // the limit is 50 %RH, so the onboard tile and slot 1 show the "C" badge.
    info.wall_tiles = WallLatch::update(0, onboard, slots, MAX_SWITCHBOT_SENSORS, now_ms, 50, 70, 2);
  }
  if (weak) {
    info.reception_low = 0x1; // slot 1 receives under half of the scans
  }
  if (drift) {
    info.drift_tiles = 0x3; // the onboard tile and slot 1 drift from the median
  }
  if (stuck) {
    info.stuck_tiles = 0x3; // the onboard tile and slot 1 send frozen readings
  }
  if (calib_due) {
    info.calib_due = 0x3; // the onboard tile and slot 1 need a new calibration
  }
  if (heat) {
    info.heat_tiles = 0x3; // the onboard tile and slot 1 feel hotter than the limit
  }
  info.sensor_battery_latch = SensorBatteryLatch::update(0, slots, MAX_SWITCHBOT_SENSORS, now_ms, DeviceConfig::DEFAULT_SENSOR_BATTERY_LIMIT_PCT);
  // Two active alerts: the humid garden sensor (limit 65 %RH) and the low sensor battery of the same slot.
  {
    AlertLimits alert_limits;
    alert_limits.humidity_trigger_pct = 65.0f;
    info.alert_tiles = AlertEvaluator::triggerTiles(onboard, slots, MAX_SWITCHBOT_SENSORS, now_ms, alert_limits);
    info.alert_mask = static_cast<uint8_t>(ALERT_HUMIDITY | ALERT_SENSOR_BATTERY);
  }
  info.config_from_sd = true;
  info.config_rejected = 2; // two rejected config.ini lines
  info.rtc_drift.has_sync = true;
  info.rtc_drift.has_drift = true;
  info.rtc_drift.drift_s = 3;
  info.rtc_drift.rate_ppm = 35;
  info.sd_free_mb = 7421;
  info.ntp_credentials = true;
  info.now_ms = 6UL * 3600000UL;
  NtpSchedule::record(info.ntp, 3600000UL, true); // last sync 5 h ago
  info.cycle_tenths = 123; // 12.3 cycles
  info.calib_oldest_days = 47; // oldest calibration of a sensor with a reading: "CAL 47D"
  info.shtc3.nack = 2;     // three failed onboard SHTC3 reads, none in a row
  info.shtc3.short_reads = 1;
  info.loopback.status = LoopbackStatus::PASS;
  info.loopback.level_db = -24;
  // Fixed sample spectrum: a fan hum near 120 Hz with harmonics and a soft broad high band
  info.spectrum.valid = true;
  for (size_t b = 0; b < SpectrumReading::BANDS; ++b) {
    const float x = static_cast<float>(b);
    const float hum = 80.0f * expf(-(x - 2.0f) * (x - 2.0f) / 4.0f);
    const float harmonic = 45.0f * expf(-(x - 9.0f) * (x - 9.0f) / 3.0f);
    const float hiss = 22.0f + 8.0f * sinf(x * 0.9f);
    float level = hum + harmonic + (x > 20.0f ? hiss : 12.0f);
    if (level > 100.0f) {
      level = 100.0f;
    }
    info.spectrum.bars[b] = static_cast<uint8_t>(level);
    const float peak = level * 1.15f + 4.0f;
    info.spectrum.peaks[b] = static_cast<uint8_t>(peak > 100.0f ? 100.0f : peak);
  }

  // Sample sensor names for the tile titles and the stats view
  DeviceConfig config;
  strcpy(config.onboard_name, "BUERO");
  strcpy(config.slot_name[0], "WOHNZIMMER");
  strcpy(config.slot_name[1], "GARTEN");
  strcpy(config.slot_name[2], "KELLER");
  strcpy(config.slot_name[3], "GARAGE");
  strcpy(config.slot_name[4], "DACHBODEN");
  config.outdoor_slot = 2;  // GARTEN is the outdoor sensor
  config.wall_frsi_pct = 70; // the stats view shows the WALL text
  if (mode == DisplayMode::SENSOR_STATS) {
    config.dry_alert_limit_rh = 45; // the stats view shows the DRY text (other scenes keep the dry limit off)
    config.heat_alert_limit_c = 27; // the stats view shows the HEAT text (other scenes keep the heat limit off)
  }
  for (size_t i = 0; i < 5; ++i) {
    memcpy(config.slot_mac[i], slots[i].mac, 6); // a name belongs to the MAC of its sensor
  }
  for (size_t i = live_slots; i < DeviceConfig::SLOT_COUNT; ++i) {
    config.slot_name[i][0] = '\0'; // no name and no fixed MAC: the slot gets no tile
    memset(config.slot_mac[i], 0, 6);
  }

  DashboardView::renderMode(
      fb,
      mode,
      onboard,
      battery,
      slots,
      MAX_SWITCHBOT_SENSORS,
      info,
      "14:32",
      now_ms,
      &history,
      &noise_history,
      &config,
      &week);
  if (invert) {
    fb.invert(); // the same step as the firmware before St7305Panel::flush
  }
}

} // namespace preview
} // namespace rlcd_panel
