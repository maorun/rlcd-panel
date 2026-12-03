#pragma once

#include <math.h>
#include <stddef.h>
#include <stdint.h>

#include "battery_monitor.h"
#include "board_pins.h"
#include "climate_math.h"
#include "pcf85063_rtc.h"
#include "shtc3_sensor.h"
#include "sparkline.h"
#include "switchbot_ble.h"

#if defined(ARDUINO) || defined(ESP_PLATFORM)
#include <Arduino.h>
#include <ESP_I2S.h>
#include <Wire.h>
#endif

namespace rlcd_panel {

// Alert kinds as bit mask. The mask is persisted in RTC memory (eight bits).
constexpr uint8_t ALERT_NONE = 0;
constexpr uint8_t ALERT_FREEZER = 1;  // a sensor reads below the freezer limit
constexpr uint8_t ALERT_HUMIDITY = 2; // a sensor reads above the mold risk limit
constexpr uint8_t ALERT_NOISE_HIGH = 4; // the hourly noise window is above the noise limit
constexpr uint8_t ALERT_SENSOR_LOST = 8; // a known external sensor sends no more packets
constexpr uint8_t ALERT_CHARGE_FULL = 16; // the cell is full on USB power (set by chargeStep)
constexpr uint8_t ALERT_VENTILATE = 32; // the outdoor air is drier than the humid indoor air
constexpr uint8_t ALERT_SENSOR_BATTERY = 64; // an external sensor reports a low battery (set by batteryStep)
constexpr uint8_t ALERT_HEAT = 128; // a tile feels hotter than the heat limit (feels-like temperature)
constexpr uint16_t CLIMATE_TILES_ALL = static_cast<uint16_t>((1u << (1 + MAX_SWITCHBOT_SENSORS)) - 1u); // bit 0 onboard, bits 1 to 10 registry slots 1 to 10
constexpr uint8_t ALERT_CLIMATE_MASK =
    ALERT_FREEZER | ALERT_HUMIDITY | ALERT_SENSOR_LOST | ALERT_VENTILATE | ALERT_HEAT; // set by AlertEvaluator
constexpr uint8_t ALERT_MASK_ALL =
    ALERT_CLIMATE_MASK | ALERT_NOISE_HIGH | ALERT_CHARGE_FULL | ALERT_SENSOR_BATTERY;

// Alert trigger limits. The release limits follow with a fixed hysteresis, so the settings from the
// card give a trigger limit only.
struct AlertLimits {
  static constexpr float FREEZER_HYSTERESIS_C = 1.0f;
  static constexpr float HUMIDITY_HYSTERESIS_PCT = 3.0f;
  static constexpr float HEAT_HYSTERESIS_C = 2.0f;

  // Ventilation advice: the indoor air must hold this much more water than the outdoor air to
  // trigger, and less than the release difference to release.
  static constexpr float VENTILATE_TRIGGER_GM3 = 2.0f;
  static constexpr float VENTILATE_RELEASE_GM3 = 1.0f;

  float freezer_trigger_c = 0.0f;
  float humidity_trigger_pct = 70.0f;
  uint8_t outdoor_slot = 0; // 0 = off, 1 to 10 = registry slot of the outdoor sensor
  uint32_t stale_timeout_ms = SENSOR_STALE_TIMEOUT_MS; // a slot without a packet for longer is stale
  uint16_t climate_tiles = CLIMATE_TILES_ALL; // tiles of the freezer and mold alerts: bit 0 onboard, bits 1 to 10 slots 1 to 10

  float heat_trigger_c = 0.0f; // feels-like limit in C, 0 = off

  // mold_alert_delay_h: ALERT_HUMIDITY rises for a tile only when the newest N hourly samples of its
  // history are also above the limit. 0 = off. `history` indexes the tiles (0 onboard, 1 to 10 slots);
  // without it a delay above 0 gives no rise.
  uint8_t mold_delay_h = 0;
  // heat_alert_delay_h: ALERT_HEAT rises for a tile only when the newest N hourly temperature and humidity
  // pairs of its history also give a feels-like value at or above the limit. 0 = off. Uses `history` too.
  uint8_t heat_delay_h = 0;
  // freeze_alert_delay_h: ALERT_FREEZER rises for a tile only when the newest N hourly temperature samples
  // of its history are also at or below the limit. 0 = off. Uses `history` too.
  uint8_t freeze_delay_h = 0;
  const ClimateHistory* history = nullptr;

  float heatReleaseC() const { return heat_trigger_c - HEAT_HYSTERESIS_C; }
  float freezerReleaseC() const { return freezer_trigger_c + FREEZER_HYSTERESIS_C; }
  float humidityReleasePct() const { return humidity_trigger_pct - HUMIDITY_HYSTERESIS_PCT; }
};

// Timed mute (console SNOOZE <M>). The start stamp is the RTC-backed clock (nowMs()), the length is in minutes. While
// the snooze is active, the chime logic works as for the mute flag. The unsigned difference is safe over the 32-bit
// clock wrap. Minutes 0 is off. The wake cycle clears a snooze that `expired`, so a clock wrap
// after 49 days never revives it.
struct Snooze {
  static constexpr uint16_t MAX_MINUTES = 720;
  static constexpr uint32_t MS_PER_MINUTE = 60000UL;

  uint32_t start_ms = 0;
  uint16_t minutes = 0;

  bool active(uint32_t now_ms) const {
    return minutes != 0 && static_cast<uint32_t>(now_ms - start_ms) < static_cast<uint32_t>(minutes) * MS_PER_MINUTE;
  }

  // True for a snooze that ran out: the fields are still set.
  bool expired(uint32_t now_ms) const { return minutes != 0 && !active(now_ms); }

  // Seconds to the end, 0 when not active.
  uint32_t remainingS(uint32_t now_ms) const {
    if (!active(now_ms)) {
      return 0;
    }
    const uint32_t total_s = static_cast<uint32_t>(minutes) * 60UL;
    return total_s - static_cast<uint32_t>(now_ms - start_ms) / 1000UL;
  }

  void start(uint32_t now_ms, uint16_t length_min) {
    start_ms = length_min == 0 ? 0 : now_ms;
    minutes = length_min;
  }
  void clear() { start(0, 0); }

  // RTC check: minutes above the limit and a stamp without minutes are corrupt.
  bool valid() const { return minutes <= MAX_MINUTES && (minutes != 0 || start_ms == 0); }
};

// Decoupled threshold evaluator. It has no hardware dependency, so the host tests build it.
// Each alert has a trigger limit and a release limit (hysteresis), so a reading at the limit
// does not chime on every wake cycle.
class AlertEvaluator {
public:
  // Default limits; AlertLimits carries the values of config.ini.
  static constexpr float FREEZER_TRIGGER_C = 0.0f;   // alert below this temperature
  static constexpr float FREEZER_RELEASE_C = 1.0f;   // clear at or above this temperature
  static constexpr float HUMIDITY_TRIGGER_PCT = 70.0f; // alert above this humidity (mold risk)
  static constexpr float HUMIDITY_RELEASE_PCT = 67.0f; // clear at or below this humidity

  // Calls `visit(temperature_c, humidity_pct, tile)` for each usable climate tile: the onboard tile (0) and each valid,
  // fresh slot (1 to 10) inside AlertLimits::climate_tiles. evaluate() and triggerTiles() share it, so both read the
  // same tiles.
  template <typename Visit>
  static void forEachUsableTile(const Shtc3Reading& onboard, const SwitchBotReading* slots, size_t slot_count,
                                uint32_t now_ms, const AlertLimits& limits, Visit&& visit) {
    if (onboard.valid && (limits.climate_tiles & 1) != 0) {
      visit(onboard.temperature_c, onboard.humidity_pct, static_cast<size_t>(0));
    }
    for (size_t i = 0; slots != nullptr && i < slot_count; ++i) {
      const SwitchBotReading& r = slots[i];
      if (i < MAX_SWITCHBOT_SENSORS && (limits.climate_tiles & (2u << i)) != 0 && r.valid &&
          !r.isStale(now_ms, limits.stale_timeout_ms)) {
        visit(r.temperature_c, static_cast<float>(r.humidity_pct), i + 1);
      }
    }
  }

  // Returns the active climate alert mask (ALERT_CLIMATE_MASK bits only; the noise bit is never
  // set here, so combine the result with withClimate()). `previous` is the mask of the last wake cycle: an active
  // alert stays active until a usable sensor passed its release limit and no usable sensor
  // is above it; with no usable reading the alert holds. Invalid, stale and NaN readings are
  // ignored, and so are the tiles outside AlertLimits::climate_tiles (they count as tiles without a
  // usable reading; the mask only affects the freezer and mold alerts).
  // One bit covers all sensors: a second sensor that enters the alert does not chime.
  // ALERT_SENSOR_LOST does not latch: it is on while one valid slot is stale and off when each valid
  // slot sends again. A slot that was never valid does not set it.
  static uint8_t evaluate(
      uint8_t previous,
      const Shtc3Reading& onboard,
      const SwitchBotReading* slots,
      size_t slot_count,
      uint32_t now_ms,
      const AlertLimits& limits = AlertLimits{}) {
    Tally tally;
    tally.limits = limits;
    forEachUsableTile(onboard, slots, slot_count, now_ms, limits,
                      [&](float temperature_c, float humidity_pct, size_t tile) {
                        tally.add(temperature_c, humidity_pct, tile);
                      });
    uint8_t mask = ALERT_NONE;
    if (SwitchBotRegistry::anyStale(slots, slot_count, now_ms, limits.stale_timeout_ms)) {
      mask |= ALERT_SENSOR_LOST;
    }
    if (ventilate(previous, onboard, slots, slot_count, now_ms, limits)) {
      mask |= ALERT_VENTILATE;
    }
    // Without a usable reading the latch holds: a sensor that drops out must not clear an alert,
    // or its return would chime again.
    const bool cold_hold = tally.cold_hold || !tally.have_temperature;
    const bool humid_hold = tally.humid_hold || !tally.have_humidity;
    // An empty tile mask switches both alerts off: they clear and never hold.
    if ((limits.climate_tiles & CLIMATE_TILES_ALL) == 0) {
      return mask;
    }
    // The heat alert never holds without a usable reading: it releases at once.
    if (limits.heat_trigger_c > 0.0f &&
        (tally.heat_trigger || ((previous & ALERT_HEAT) != 0 && tally.heat_hold))) {
      mask |= ALERT_HEAT;
    }
    if (tally.cold_trigger || ((previous & ALERT_FREEZER) != 0 && cold_hold)) {
      mask |= ALERT_FREEZER;
    }
    if (tally.humid_trigger || ((previous & ALERT_HUMIDITY) != 0 && humid_hold)) {
      mask |= ALERT_HUMIDITY;
    }
    return mask;
  }

  // Tiles that are at or beyond the trigger limit now (bit 0 onboard, bits 1 to 10 slots 1 to 10). The rules
  // match evaluate(): the climate_tiles mask, the delays, fresh readings only. A held alert whose tiles are all
  // below the trigger limit gives an empty mask. ventilate is bit 0 while the advice holds without a latch.
  struct TriggerTiles {
    uint16_t freezer = 0;
    uint16_t humidity = 0;
    uint16_t sensor_lost = 0; // valid slots without a packet for the stale timeout
    uint16_t ventilate = 0;
    uint16_t heat = 0;
  };

  static TriggerTiles triggerTiles(const Shtc3Reading& onboard, const SwitchBotReading* slots, size_t slot_count,
                                   uint32_t now_ms, const AlertLimits& limits = AlertLimits{}) {
    TriggerTiles tiles;
    forEachUsableTile(onboard, slots, slot_count, now_ms, limits,
                      [&](float temperature_c, float humidity_pct, size_t tile) {
                        Tally tally;
                        tally.limits = limits;
                        tally.add(temperature_c, humidity_pct, tile);
                        const uint16_t bit = static_cast<uint16_t>(1u << tile);
                        tiles.freezer = static_cast<uint16_t>(tiles.freezer | (tally.cold_trigger ? bit : 0u));
                        tiles.humidity = static_cast<uint16_t>(tiles.humidity | (tally.humid_trigger ? bit : 0u));
                        if (limits.heat_trigger_c > 0.0f && tally.heat_trigger) {
                          tiles.heat = static_cast<uint16_t>(tiles.heat | bit);
                        }
                      });
    for (size_t i = 0; slots != nullptr && i < slot_count && i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (slots[i].valid && slots[i].isStale(now_ms, limits.stale_timeout_ms)) {
        tiles.sensor_lost = static_cast<uint16_t>(tiles.sensor_lost | (2u << i));
      }
    }
    if (ventilate(ALERT_NONE, onboard, slots, slot_count, now_ms, limits)) {
      tiles.ventilate = 1;
    }
    return tiles;
  }

  // The mute flag or a running snooze: both silence the chime.
  // BOOT button mute press: unmuting via button is disabled, so pressing BOOT only mutes
  // (and clears any running snooze). Returns true when `muted` changed from false to true.
  static bool applyBootMute(bool& muted, Snooze& snooze) {
    snooze.clear();
    if (muted) {
      return false;
    }
    muted = true;
    return true;
  }

  static bool silenced(bool muted, const Snooze& snooze, uint32_t now_ms) {
    return muted || snooze.active(now_ms);
  }

  // Alerts that switched on since the last cycle and may sound. Mute and quiet hours suppress the
  // sound only; the caller still stores the new mask, so unmuting or the end of the quiet hours
  // never replays an old alert. A cleared bit of `chime_mask` (chime_alert_mask in config.ini)
  // silences that alert in the same way.
  static uint8_t chimeBits(bool muted, uint8_t previous, uint8_t current, bool quiet,
                           uint8_t chime_mask = ALERT_MASK_ALL) {
    if (muted || quiet) {
      return ALERT_NONE;
    }
    return static_cast<uint8_t>(current & ~previous & chime_mask & ALERT_MASK_ALL);
  }

  // Reminder for an alert that stays active. `repeat_h` is chime_repeat_h (0 = off). The stamp is the
  // clock value of the last chime or of the last rising edge. After `repeat_h` hours the chime of the
  // lowest active bit sounds again. ALERT_CHARGE_FULL never repeats. Mute, quiet hours and a cleared
  // bit of `chime_mask` suppress the sound, but the stamp advances in each due case (and always while repeat_h is 0): a suppressed
  // reminder is skipped, so no chime plays at the end of the quiet hours. The unsigned difference
  // is safe over the 32-bit clock wrap.
  struct Repeat {
    uint8_t chime;
    uint32_t stamp;
  };

  static constexpr uint32_t REPEAT_MS_PER_H = 3600000UL;

  static uint8_t repeatableBits(uint8_t mask) {
    return static_cast<uint8_t>(mask & ALERT_MASK_ALL & ~ALERT_CHARGE_FULL);
  }

  // Stamp after one alert step: a rising edge of a bit that chime_alert_mask allows restarts the timer,
  // also while mute or quiet hours suppress the sound. A bit that the mask silences, and ALERT_CHARGE_FULL,
  // leave the timer as it is.
  static uint32_t edgeStamp(uint8_t previous, uint8_t current, uint8_t chime_mask, uint32_t last_ms, uint32_t now_ms) {
    const uint8_t rising = static_cast<uint8_t>(repeatableBits(current) & ~previous & chime_mask);
    return rising != 0 ? now_ms : last_ms;
  }

  // Bits that the user acknowledged (ACK <N>) stay active but never repeat. A bit that went off is no longer
  // acknowledged, so the next rise chimes again.
  static uint8_t ackAfter(uint8_t ack, uint8_t mask) {
    return static_cast<uint8_t>(ack & mask & ALERT_MASK_ALL);
  }

  static Repeat repeat(bool muted, uint8_t mask, bool quiet, uint8_t chime_mask, uint8_t repeat_h,
                       uint32_t last_ms, uint32_t now_ms, uint8_t ack_mask = ALERT_NONE) {
    const uint8_t active = static_cast<uint8_t>(repeatableBits(mask) & ~ack_mask);
    if (repeat_h == 0) {
      return {ALERT_NONE, now_ms}; // off: the stamp follows the clock, so enabling the key never chimes at once
    }
    if (active == 0 ||
        static_cast<uint32_t>(now_ms - last_ms) < static_cast<uint32_t>(repeat_h) * REPEAT_MS_PER_H) {
      return {ALERT_NONE, last_ms};
    }
    const uint8_t audible = static_cast<uint8_t>(active & chime_mask);
    if (muted || quiet || audible == 0) {
      return {ALERT_NONE, now_ms};
    }
    return {static_cast<uint8_t>(audible & static_cast<uint8_t>(-static_cast<int>(audible))), now_ms};
  }

  // Mask to store and bits to sound for one alert step. The mask is stored in each case, so
  // unmuting or the end of the quiet hours never replays an old alert.
  struct Step {
    uint8_t mask;
    uint8_t chime;
  };

  static Step step(bool muted, uint8_t previous, uint8_t current, bool quiet, uint8_t chime_mask = ALERT_MASK_ALL) {
    return {static_cast<uint8_t>(current & ALERT_MASK_ALL),
            chimeBits(muted, previous, current, quiet, chime_mask)};
  }

  // Climate check: the noise bit of the last window stays.
  static Step climateStep(bool muted, uint8_t previous, uint8_t climate, bool quiet,
                          uint8_t chime_mask = ALERT_MASK_ALL) {
    return step(muted, previous, withClimate(previous, climate), quiet, chime_mask);
  }

  // Charge check: the cell reached 100 % on USB power. The other bits stay.
  static Step chargeStep(bool muted, uint8_t previous, const BatteryReading& battery, bool quiet,
                         uint8_t chime_mask = ALERT_MASK_ALL) {
    const bool full = BatteryMonitor::updateChargeFull(battery, (previous & ALERT_CHARGE_FULL) != 0);
    const uint8_t current =
        static_cast<uint8_t>((previous & ~ALERT_CHARGE_FULL) | (full ? ALERT_CHARGE_FULL : ALERT_NONE));
    return step(muted, previous, current, quiet, chime_mask);
  }

  // Battery check of the external sensors: the bit is on while one slot latch is set, so only the
  // first latch that switches on chimes. The other bits stay.
  static Step batteryStep(bool muted, uint8_t previous, uint8_t latch_bits, bool quiet,
                          uint8_t chime_mask = ALERT_MASK_ALL) {
    const uint8_t current = static_cast<uint8_t>(
        (previous & ~ALERT_SENSOR_BATTERY) | ((latch_bits & SensorBatteryLatch::ALL_MASK) != 0 ? ALERT_SENSOR_BATTERY : ALERT_NONE));
    return step(muted, previous, current, quiet, chime_mask);
  }

  // Keeps the bits of `mask` outside the climate alerts and replaces the climate bits.
  static uint8_t withClimate(uint8_t mask, uint8_t climate) {
    return static_cast<uint8_t>((mask & ~ALERT_CLIMATE_MASK) | (climate & ALERT_CLIMATE_MASK));
  }

private:
  // Ventilation advice: the indoor humidity is above the mold limit and the outdoor air holds at
  // least VENTILATE_TRIGGER_GM3 less water. An active advice holds until the difference falls below
  // VENTILATE_RELEASE_GM3 or the indoor humidity is HUMIDITY_HYSTERESIS_PCT below the limit. An
  // off, empty, stale or invalid outdoor slot and an invalid indoor reading give no advice and clear
  // the latch: unlike the other alerts, the advice is only true while both readings are fresh.
  static bool ventilate(uint8_t previous, const Shtc3Reading& onboard, const SwitchBotReading* slots,
                        size_t slot_count, uint32_t now_ms, const AlertLimits& limits) {
    if (limits.outdoor_slot == 0 || limits.outdoor_slot > slot_count || slots == nullptr || !onboard.valid) {
      return false;
    }
    const SwitchBotReading& outdoor = slots[limits.outdoor_slot - 1];
    if (!outdoor.valid || outdoor.isStale(now_ms, limits.stale_timeout_ms)) {
      return false;
    }
    const float indoor_gm3 = ClimateMath::absoluteHumidityGm3(onboard.temperature_c, onboard.humidity_pct);
    const float outdoor_gm3 =
        ClimateMath::absoluteHumidityGm3(outdoor.temperature_c, static_cast<float>(outdoor.humidity_pct));
    if (indoor_gm3 < 0.0f || outdoor_gm3 < 0.0f) {
      return false;
    }
    const float difference = indoor_gm3 - outdoor_gm3;
    if (onboard.humidity_pct > limits.humidity_trigger_pct && difference >= AlertLimits::VENTILATE_TRIGGER_GM3) {
      return true;
    }
    return (previous & ALERT_VENTILATE) != 0 && onboard.humidity_pct > limits.humidityReleasePct() &&
           difference >= AlertLimits::VENTILATE_RELEASE_GM3;
  }

  struct Tally {
    AlertLimits limits;
    bool cold_trigger = false;
    bool cold_hold = false;
    bool humid_trigger = false;
    bool humid_hold = false;
    bool heat_trigger = false;
    bool heat_hold = false;
    bool have_temperature = false;
    bool have_humidity = false;

    // True when the delay allows a rise of the tile: delay 0, or the newest N samples are above the limit.
    bool delayPassed(size_t tile) const {
      if (limits.mold_delay_h == 0) {
        return true;
      }
      if (limits.history == nullptr || tile >= ClimateHistory::SLOT_COUNT) {
        return false;
      }
      const uint16_t limit_tenths = static_cast<uint16_t>(HumidityHistory::encode(limits.humidity_trigger_pct));
      return limits.history->slots[tile].newestAbove(limits.mold_delay_h, limit_tenths);
    }

    // True when the heat delay allows a rise of the tile: delay 0, or each of the newest N sample pairs
    // (temperature and humidity of the same index) gives a feels-like value at or above the limit.
    // Keep the guards (delay 0, no history, tile bound) identical to delayPassed above.
    bool heatDelayPassed(size_t tile) const {
      if (limits.heat_delay_h == 0) {
        return true;
      }
      if (limits.history == nullptr || tile >= ClimateHistory::SLOT_COUNT) {
        return false;
      }
      const TemperatureHistory& temps = limits.history->temperatures[tile];
      const HumidityHistory& hums = limits.history->slots[tile];
      const size_t n = limits.heat_delay_h;
      // Both pushes are independent, so unequal sizes show a skipped sample: the pairs may not align.
      if (temps.size() != hums.size() || temps.size() < n) {
        return false;
      }
      for (size_t k = 0; k < n; ++k) {
        const float feels = limits.history->pairHeatIndexC(tile, temps.size() - 1 - k);
        if (isnan(feels) || feels < limits.heat_trigger_c) {
          return false;
        }
      }
      return true;
    }

    // True when the freeze delay allows a rise of the tile: delay 0, or the newest N hourly temperature
    // samples are all at or below the limit. Keep the guards identical to delayPassed above.
    bool freezeDelayPassed(size_t tile) const {
      if (limits.freeze_delay_h == 0) {
        return true;
      }
      if (limits.history == nullptr || tile >= ClimateHistory::SLOT_COUNT) {
        return false;
      }
      // A sample is stored rounded to 0.1 C; compare in the same unit, rounded down for a limit between steps.
      const int16_t limit_tenths = static_cast<int16_t>(floorf(limits.freezer_trigger_c * 10.0f + 0.001f)); // the small bias absorbs float error at an exact step
      return limits.history->temperatures[tile].newestAtOrBelow(limits.freeze_delay_h, limit_tenths);
    }

    void add(float temperature_c, float humidity_pct, size_t tile) {
      have_temperature = have_temperature || !isnan(temperature_c);
      have_humidity = have_humidity || !isnan(humidity_pct);
      if (!isnan(temperature_c)) {
        cold_trigger = cold_trigger || (temperature_c < limits.freezer_trigger_c && freezeDelayPassed(tile));
        cold_hold = cold_hold || temperature_c < limits.freezerReleaseC();
      }
      const float feels = ClimateMath::heatIndexC(temperature_c, humidity_pct);
      if (!isnan(feels)) {
        heat_trigger = heat_trigger || (feels >= limits.heat_trigger_c && heatDelayPassed(tile));
        heat_hold = heat_hold || feels > limits.heatReleaseC();
      }
      if (!isnan(humidity_pct)) {
        humid_trigger = humid_trigger || (humidity_pct > limits.humidity_trigger_pct && delayPassed(tile));
        humid_hold = humid_hold || humidity_pct > limits.humidityReleasePct();
      }
    }
  };
};

// Loud noise evaluator for the hourly 5 s noise window. It has no hardware dependency. The alert
// switches on above the limit and off at RELEASE_HYSTERESIS_DB below it. Between the two the
// previous state holds. A limit of 0 is off. A missing or invalid reading holds the latch, so a
// failed window never clears an alert and its return never chimes again.
class NoiseAlertEvaluator {
public:
  static constexpr int RELEASE_HYSTERESIS_DB = 5;
  static constexpr uint8_t LIMIT_OFF = 0;
  static constexpr uint8_t MIN_LIMIT_DB = 40;
  static constexpr uint8_t MAX_LIMIT_DB = 100;

  // A limit is usable when it is off or inside the range.
  static bool limitValid(uint8_t limit_db) {
    return limit_db == LIMIT_OFF || (limit_db >= MIN_LIMIT_DB && limit_db <= MAX_LIMIT_DB);
  }

  // Returns `previous` with the ALERT_NOISE_HIGH bit updated. Other bits stay unchanged.
  static uint8_t evaluate(uint8_t previous, bool reading_valid, int level_db, uint8_t limit_db) {
    const uint8_t others = static_cast<uint8_t>(previous & ~ALERT_NOISE_HIGH);
    if (limit_db == LIMIT_OFF || !limitValid(limit_db)) {
      return others;
    }
    if (!reading_valid) {
      return previous;
    }
    if (level_db > static_cast<int>(limit_db)) {
      return static_cast<uint8_t>(others | ALERT_NOISE_HIGH);
    }
    if ((previous & ALERT_NOISE_HIGH) != 0 && level_db > static_cast<int>(limit_db) - RELEASE_HYSTERESIS_DB) {
      return previous;
    }
    return others;
  }

  // Noise check after a window: the climate bits stay.
  static AlertEvaluator::Step step(
      bool muted, uint8_t previous, bool reading_valid, int level_db, uint8_t limit_db, bool quiet,
      uint8_t chime_mask = ALERT_MASK_ALL) {
    return AlertEvaluator::step(muted, previous, evaluate(previous, reading_valid, level_db, limit_db), quiet,
                                chime_mask);
  }
};

// Daily window in local RTC time in which no chime sounds. The window starts at start and ends
// before end (end excluded). It may cross midnight (22:00..07:00). start == end is an empty
// window: quiet hours are never active.
struct QuietHoursWindow {
  uint8_t start_hour = 22;
  uint8_t start_minute = 0;
  uint8_t end_hour = 7;
  uint8_t end_minute = 0;

  static QuietHoursWindow fromHours(uint8_t start_hour, uint8_t end_hour) {
    QuietHoursWindow w;
    w.start_hour = start_hour;
    w.end_hour = end_hour;
    return w;
  }

  // False for an out-of-range time or window bound, so a corrupt value never suppresses a chime.
  bool isInQuietHours(uint8_t hour, uint8_t minute) const {
    if (hour > 23 || minute > 59 || start_hour > 23 || start_minute > 59 || end_hour > 23 ||
        end_minute > 59) {
      return false;
    }
    const uint16_t now = static_cast<uint16_t>(hour * 60 + minute);
    const uint16_t start = static_cast<uint16_t>(start_hour * 60 + start_minute);
    const uint16_t end = static_cast<uint16_t>(end_hour * 60 + end_minute);
    if (start == end) {
      return false;
    }
    if (start < end) {
      return now >= start && now < end;
    }
    return now >= start || now < end; // crosses midnight
  }

  // Quiet hours are active only with a valid RTC time. Without one the chime must sound.
  bool isActive(const RtcTime& time) const {
    return time.valid && !time.oscillator_stopped && isInQuietHours(time.hour, time.minute);
  }
};

// One note of a chime. A frequency of 0 is a pause.
struct ChimeNote {
  uint16_t freq_hz;
  uint16_t duration_ms;
};

struct ChimePattern {
  const ChimeNote* notes;
  uint8_t count;
};

// Decoupled PCM synthesizer: 16-bit mono sine tones. Any sample is a pure function of its
// index, so the driver streams small chunks and needs no large buffer.
class ChimeSynth {
public:
  static constexpr uint32_t SAMPLE_RATE_HZ = 16000;
  static constexpr uint8_t DEFAULT_VOLUME_PCT = 0; // silent by default
  static constexpr uint8_t MAX_VOLUME_PCT = 100;
  static constexpr uint32_t RAMP_MS = 5; // linear fade in and out against clicks
  static constexpr uint32_t SAMPLES_PER_MS = SAMPLE_RATE_HZ / 1000;

  // Freezer: three short high beeps. Humidity: two notes, rising. Noise: two high beeps, then a
  // lower note. Sensor lost: one low note. Charge full: two notes, falling. Ventilate: three notes, rising. Sensor battery: two low notes, falling. Heat: two short high notes, rising.
  static ChimePattern pattern(uint8_t alert_bit) {
    static const ChimeNote FREEZER[] = {{880, 120}, {0, 80}, {880, 120}, {0, 80}, {880, 120}};
    static const ChimeNote HUMIDITY[] = {{660, 160}, {0, 40}, {880, 240}};
    static const ChimeNote NOISE[] = {{988, 100}, {0, 60}, {988, 100}, {0, 60}, {660, 260}};
    static const ChimeNote SENSOR_LOST[] = {{440, 400}};
    static const ChimeNote CHARGE_FULL[] = {{988, 160}, {0, 40}, {660, 260}};
    static const ChimeNote VENTILATE[] = {{784, 120}, {0, 40}, {1047, 120}, {0, 40}, {1319, 200}};
    static const ChimeNote SENSOR_BATTERY[] = {{523, 160}, {0, 40}, {392, 300}};
    static const ChimeNote HEAT[] = {{1319, 100}, {0, 60}, {1568, 160}};
    switch (alert_bit) {
      case ALERT_NOISE_HIGH: return {NOISE, sizeof(NOISE) / sizeof(NOISE[0])};
      case ALERT_FREEZER: return {FREEZER, sizeof(FREEZER) / sizeof(FREEZER[0])};
      case ALERT_HUMIDITY: return {HUMIDITY, sizeof(HUMIDITY) / sizeof(HUMIDITY[0])};
      case ALERT_SENSOR_LOST: return {SENSOR_LOST, sizeof(SENSOR_LOST) / sizeof(SENSOR_LOST[0])};
      case ALERT_CHARGE_FULL: return {CHARGE_FULL, sizeof(CHARGE_FULL) / sizeof(CHARGE_FULL[0])};
      case ALERT_VENTILATE: return {VENTILATE, sizeof(VENTILATE) / sizeof(VENTILATE[0])};
      case ALERT_SENSOR_BATTERY: return {SENSOR_BATTERY, sizeof(SENSOR_BATTERY) / sizeof(SENSOR_BATTERY[0])};
      case ALERT_HEAT: return {HEAT, sizeof(HEAT) / sizeof(HEAT[0])};
      default: return {nullptr, 0};
    }
  }

  // Short single tone that confirms unmuting. It differs from both alert chimes.
  static ChimePattern confirmPattern() {
    static const ChimeNote CONFIRM[] = {{1320, 80}};
    return {CONFIRM, 1};
  }

  static uint32_t totalSamples(const ChimePattern& p) {
    uint32_t total = 0;
    for (uint8_t i = 0; p.notes != nullptr && i < p.count; ++i) {
      total += static_cast<uint32_t>(p.notes[i].duration_ms) * SAMPLES_PER_MS;
    }
    return total;
  }

  // Writes up to `count` samples starting at sample index `start`. Returns the number written;
  // 0 at or after the end of the pattern. Volume is a percentage of full scale (clamped).
  static size_t render(
      const ChimePattern& p, uint8_t volume_pct, uint32_t start, int16_t* out, size_t count) {
    if (p.notes == nullptr || out == nullptr) {
      return 0;
    }
    const uint32_t volume = volume_pct > MAX_VOLUME_PCT ? MAX_VOLUME_PCT : volume_pct;
    const float amplitude = 32767.0f * static_cast<float>(volume) / 100.0f;
    uint32_t note_start = 0;
    uint8_t n = 0;
    size_t written = 0;
    uint32_t index = start;
    while (written < count && n < p.count) {
      const uint32_t note_len = static_cast<uint32_t>(p.notes[n].duration_ms) * SAMPLES_PER_MS;
      if (index >= note_start + note_len) {
        note_start += note_len;
        ++n;
        continue;
      }
      out[written++] = sample(p.notes[n], note_len, index - note_start, amplitude);
      ++index;
    }
    return written;
  }

private:
  static int16_t sample(const ChimeNote& note, uint32_t note_len, uint32_t local, float amplitude) {
    if (note.freq_hz == 0) {
      return 0;
    }
    uint32_t ramp = RAMP_MS * SAMPLES_PER_MS;
    if (ramp * 2 > note_len) {
      ramp = note_len / 2;
    }
    float envelope = 1.0f;
    if (ramp > 0 && local < ramp) {
      envelope = static_cast<float>(local) / static_cast<float>(ramp);
    } else if (ramp > 0 && note_len - 1 - local < ramp) {
      envelope = static_cast<float>(note_len - 1 - local) / static_cast<float>(ramp);
    }
    // Integer phase keeps the tone exact for long notes.
    const uint32_t phase = static_cast<uint32_t>(
        (static_cast<uint64_t>(note.freq_hz) * local) % SAMPLE_RATE_HZ);
    const float angle = 6.28318530718f * static_cast<float>(phase) / static_cast<float>(SAMPLE_RATE_HZ);
    return static_cast<int16_t>(lrintf(amplitude * envelope * sinf(angle)));
  }
};

// ES8311 register writes (reg, value). Derived from the Espressif reference driver for 16-bit
// I2S slave mode, MCLK = 256 x 16 kHz. The chip needs MCLK running before this sequence.
struct Es8311Reg {
  uint8_t reg;
  uint8_t value;
};

namespace es8311 {

constexpr Es8311Reg INIT_SEQUENCE[] = {
    {0x00, 0x1F}, // reset
    {0x00, 0x00},
    {0x00, 0x80}, // power on, slave mode
    {0x01, 0x3F}, // all clocks on, MCLK from pin
    {0x02, 0x00}, // pre-divider 1, multiplier 1
    {0x03, 0x10}, // ADC oversampling
    {0x04, 0x10}, // DAC oversampling
    {0x05, 0x00}, // ADC and DAC divider 1
    {0x06, 0x03}, // BCLK divider 4
    {0x07, 0x00}, // LRCK divider high
    {0x08, 0xFF}, // LRCK divider low (256)
    {0x09, 0x0C}, // I2S, 16-bit input
    {0x0A, 0x0C}, // I2S, 16-bit output
    {0x0D, 0x01}, // power up analog circuits
    {0x0E, 0x02}, // enable analog PGA and ADC modulator
    {0x12, 0x00}, // power up DAC
    {0x13, 0x10}, // enable output to headphone driver
    {0x1C, 0x6A}, // ADC equalizer bypass
    {0x37, 0x08}, // DAC equalizer bypass
    {0x31, 0x00}, // unmute DAC
    {0x32, 0xBF}, // DAC volume 0 dB
};

constexpr Es8311Reg SHUTDOWN_SEQUENCE[] = {
    {0x32, 0x00}, // DAC volume to minimum
    {0x31, 0x60}, // mute DAC
    {0x12, 0x02}, // power down DAC
    {0x0D, 0xFA}, // power down analog circuits
    {0x00, 0x00}, // power down state machine
};

} // namespace es8311

// Runs one playback against a hardware layer. The layer type provides:
//   bool beginBus(); bool configureCodec(); void setAmplifier(bool on);
//   bool write(const int16_t* samples, size_t count); void drain();
//   void shutdownCodec(); void endBus();
// The amplifier is on only while samples play and is off on every exit path, because a powered
// amplifier drains the battery in deep sleep. Returns true when the chime played.
class AudioSequencer {
public:
  static constexpr size_t CHUNK_SAMPLES = 256;

  template <typename Hal>
  static bool play(Hal& hal, uint8_t alert_bits, uint8_t volume_pct) {
    if ((alert_bits & ALERT_MASK_ALL) == 0) {
      return false;
    }
    ChimePattern patterns[8];
    uint8_t count = 0;
    if ((alert_bits & ALERT_FREEZER) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_FREEZER);
    if ((alert_bits & ALERT_HUMIDITY) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_HUMIDITY);
    if ((alert_bits & ALERT_NOISE_HIGH) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_NOISE_HIGH);
    if ((alert_bits & ALERT_SENSOR_LOST) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_SENSOR_LOST);
    if ((alert_bits & ALERT_CHARGE_FULL) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_CHARGE_FULL);
    if ((alert_bits & ALERT_VENTILATE) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_VENTILATE);
    if ((alert_bits & ALERT_SENSOR_BATTERY) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_SENSOR_BATTERY);
    if ((alert_bits & ALERT_HEAT) != 0) patterns[count++] = ChimeSynth::pattern(ALERT_HEAT);
    return playPatterns(hal, patterns, count, volume_pct);
  }

  // Plays the chime of one alert bit (a single bit, not a mask) once, for the console command BEEP.
  // The bit needs no entry in chime_alert_mask. Same power-down path as play().
  template <typename Hal>
  static bool playTest(Hal& hal, uint8_t alert_bit, uint8_t volume_pct) {
    const ChimePattern pattern = ChimeSynth::pattern(alert_bit);
    if (pattern.count == 0) {
      return false;
    }
    return playPatterns(hal, &pattern, 1, volume_pct);
  }

  template <typename Hal>
  static bool playConfirm(Hal& hal, uint8_t volume_pct) {
    const ChimePattern pattern = ChimeSynth::confirmPattern();
    return playPatterns(hal, &pattern, 1, volume_pct);
  }

private:
  template <typename Hal>
  static bool playPatterns(Hal& hal, const ChimePattern* patterns, uint8_t count, uint8_t volume_pct) {
    if (volume_pct == 0) {
      return false;
    }
    bool played = false;
    if (hal.beginBus() && hal.configureCodec()) {
      hal.setAmplifier(true);
      played = true;
      for (uint8_t i = 0; i < count && played; ++i) {
        played = stream(hal, patterns[i], volume_pct);
      }
      hal.drain(); // let the queued samples play out before the codec shuts down
    }
    hal.setAmplifier(false);
    hal.shutdownCodec();
    hal.endBus();
    return played;
  }

  // Returns false when the hardware layer rejects a write.
  template <typename Hal>
  static bool stream(Hal& hal, const ChimePattern& pattern, uint8_t volume_pct) {
    int16_t chunk[CHUNK_SAMPLES];
    uint32_t pos = 0;
    for (;;) {
      const size_t n = ChimeSynth::render(pattern, volume_pct, pos, chunk, CHUNK_SAMPLES);
      if (n == 0) {
        return true;
      }
      if (!hal.write(chunk, n)) {
        return false;
      }
      pos += static_cast<uint32_t>(n);
    }
  }
};

#if defined(ARDUINO) || defined(ESP_PLATFORM)

// ESP32-S3 hardware layer: ES8311 over the shared I2C bus (already started), I2S std mode with
// MCLK output, and the PA_CTRL pin of the speaker amplifier.
class Es8311Hal {
public:
  bool beginBus() {
    i2s_.setPins(PIN_I2S_BCLK, PIN_I2S_LRCLK, PIN_I2S_DOUT, PIN_I2S_DIN, PIN_I2S_MCLK);
    bus_open_ = i2s_.begin(
        I2S_MODE_STD, ChimeSynth::SAMPLE_RATE_HZ, I2S_DATA_BIT_WIDTH_16BIT, I2S_SLOT_MODE_MONO);
    return bus_open_;
  }

  bool configureCodec() {
    delay(5); // MCLK settles
    for (const Es8311Reg& r : es8311::INIT_SEQUENCE) {
      if (!writeReg(r)) {
        return false;
      }
    }
    delay(20); // DAC output settles before the amplifier turns on
    return true;
  }

  // pinMode() first, then digitalWrite(): required by ESP32 core 3.3.12.
  void setAmplifier(bool on) {
    pinMode(PIN_PA_CTRL, OUTPUT);
    digitalWrite(PIN_PA_CTRL, on ? HIGH : LOW);
  }

  bool write(const int16_t* samples, size_t count) {
    const size_t bytes = count * sizeof(int16_t);
    return i2s_.write(reinterpret_cast<const uint8_t*>(samples), bytes) == bytes;
  }

  // The I2S driver holds a few DMA buffers; wait until they play out.
  void drain() {
    delay(100);
  }

  void shutdownCodec() {
    if (!bus_open_) {
      return;
    }
    for (const Es8311Reg& r : es8311::SHUTDOWN_SEQUENCE) {
      writeReg(r);
    }
  }

  void endBus() {
    if (bus_open_) {
      i2s_.end();
      bus_open_ = false;
    }
  }

private:
  static bool writeReg(const Es8311Reg& r) {
    Wire.beginTransmission(I2C_ADDR_ES8311);
    Wire.write(r.reg);
    Wire.write(r.value);
    return Wire.endTransmission() == 0;
  }

  I2SClass i2s_;
  bool bus_open_ = false;
};

#endif

} // namespace rlcd_panel
