#pragma once

#include <stdint.h>
#include "switchbot_ble.h"

namespace rlcd_panel {

// Debounced tracking of an active-low push button. The caller reads the pin (after
// pinMode(PIN_BTN_KEY, INPUT_PULLUP)) and passes the raw level, so this class has no Arduino
// dependency and runs in the host unit tests.
class ButtonDebouncer {
public:
  static constexpr uint32_t DEFAULT_DEBOUNCE_MS = 30;

  explicit ButtonDebouncer(uint32_t debounce_ms = DEFAULT_DEBOUNCE_MS)
      : debounce_ms_(debounce_ms) {}

  // Returns true exactly once per debounced press (released -> pressed edge).
  // A button already held at the first call seeds the state and raises no event.
  // Unsigned subtraction keeps the timing correct when millis() wraps around.
  bool update(bool raw_pressed, uint32_t now_ms) {
    if (!initialized_) {
      initialized_ = true;
      stable_pressed_ = raw_pressed;
      candidate_pressed_ = raw_pressed;
      candidate_since_ms_ = now_ms;
      return false;
    }

    if (raw_pressed != candidate_pressed_) {
      candidate_pressed_ = raw_pressed;
      candidate_since_ms_ = now_ms;
      return false;
    }

    if (candidate_pressed_ != stable_pressed_ && (now_ms - candidate_since_ms_) >= debounce_ms_) {
      stable_pressed_ = candidate_pressed_;
      return stable_pressed_;
    }
    return false;
  }

  bool pressed() const {
    return stable_pressed_;
  }

private:
  uint32_t debounce_ms_;
  bool initialized_ = false;
  bool stable_pressed_ = false;
  bool candidate_pressed_ = false;
  uint32_t candidate_since_ms_ = 0;
};

// Tells a short press from a long press. begin() starts the timing at a debounced press edge.
// update() gets the debounced level: LONG fires once when the button has been down for
// LONG_PRESS_MS, SHORT fires on a release before that limit. After LONG the release gives NONE.
class LongPressDetector {
public:
  enum class Result : uint8_t { NONE, SHORT, LONG };

  static constexpr uint32_t LONG_PRESS_MS = 2000;

  void begin(uint32_t now_ms) {
    active_ = true;
    since_ms_ = now_ms;
  }

  bool active() const {
    return active_;
  }

  void cancel() {
    active_ = false;
  }

  // Unsigned subtraction keeps the timing correct when millis() wraps around.
  Result update(bool pressed, uint32_t now_ms) {
    if (!active_) {
      return Result::NONE;
    }
    if (!pressed) {
      active_ = false;
      return Result::SHORT;
    }
    if ((now_ms - since_ms_) >= LONG_PRESS_MS) {
      active_ = false;
      return Result::LONG;
    }
    return Result::NONE;
  }

private:
  bool active_ = false;
  uint32_t since_ms_ = 0;
};

enum class BootEvent : uint8_t {
  NONE,
  TOGGLE_MUTE, // short press: requests mute-only action (unmuting via BOOT is disabled)
  LOOPBACK,    // long press in the diagnostics view: speaker to microphone test
};

// BOOT button: a short press emits TOGGLE_MUTE (handled as mute-only; unmuting via BOOT is
// disabled), a long press in the diagnostics view starts the loopback test. Outside the diagnostics
// view every press emits at once. In the diagnostics view the short press waits for the release,
// so a long press never fires TOGGLE_MUTE. A button that is down at the first call raises no event.
class BootButtonController {
public:
  BootEvent update(bool raw_pressed, uint32_t now_ms, bool diagnostics_view) {
    const bool edge = button_.update(raw_pressed, now_ms);
    if (edge) {
      if (!diagnostics_view) {
        return BootEvent::TOGGLE_MUTE;
      }
      long_press_.begin(now_ms);
    }
    switch (long_press_.update(button_.pressed(), now_ms)) {
      case LongPressDetector::Result::SHORT: return BootEvent::TOGGLE_MUTE;
      case LongPressDetector::Result::LONG: return BootEvent::LOOPBACK;
      case LongPressDetector::Result::NONE:
      default: return BootEvent::NONE;
    }
  }

  // True while a press waits for its release or the long press limit.
  bool pressPending() const { return long_press_.active(); }

  // Drops a pending press, for example after a test that blocked the loop.
  void cancelPress() { long_press_.cancel(); }

private:
  ButtonDebouncer button_;
  LongPressDetector long_press_;
};

enum class ButtonEvent : uint8_t {
  NONE,
  MODE_CHANGED,
  CALIBRATE, // long press in the diagnostics view; the mode stays
  RECAPTURE, // short press in the spectrum view; the mode stays
  NEXT_SENSOR, // short press in the climate chart or week chart view; the mode stays
  NEXT_PAGE, // short press in the stats view with an active slot 4 or 5; the mode stays
};

enum class DisplayMode : uint8_t {
  DASHBOARD = 0,
  SENSOR_STATS = 1,
  SYSTEM_DIAGNOSTICS = 2,
  AUDIO_SPECTRUM = 3,
  CLIMATE_CHART = 4,
  WEEK_CHART = 5,
};

constexpr uint8_t DISPLAY_MODE_COUNT = 6;

// Number of sensors the climate chart view selects from: onboard + 10 SwitchBot slots.
constexpr uint8_t CHART_SENSOR_COUNT = 1 + MAX_SWITCHBOT_SENSORS;

// Pages of the stats view: up to 4 pages for 10 slots (3 slots per page).
constexpr uint8_t STATS_PAGE_COUNT = 4;

// Display mode state machine: every debounced press cycles DASHBOARD -> SENSOR_STATS ->
// SYSTEM_DIAGNOSTICS -> AUDIO_SPECTRUM -> CLIMATE_CHART -> WEEK_CHART -> DASHBOARD.
class DisplayModeController {
public:
  DisplayMode mode() const {
    return mode_;
  }

  void setMode(DisplayMode mode) {
    if (static_cast<uint8_t>(mode) < DISPLAY_MODE_COUNT) {
      mode_ = mode;
    }
  }

  // Sensor shown by the climate chart and week chart views: 0 is the onboard sensor, 1 to 5 the registry slots.
  uint8_t chartSensor() const {
    return chart_sensor_;
  }

  // Ignores an index outside 0..CHART_SENSOR_COUNT - 1.
  void setChartSensor(uint8_t sensor) {
    if (sensor < CHART_SENSOR_COUNT) {
      chart_sensor_ = sensor;
    }
  }

  // Selects the next sensor and wraps from the last one to the onboard sensor.
  void nextChartSensor() {
    chart_sensor_ = static_cast<uint8_t>((chart_sensor_ + 1) % CHART_SENSOR_COUNT);
  }

  // Page of the stats view: 0 to STATS_PAGE_COUNT - 1. Ignores an invalid value.
  uint8_t statsPage() const {
    return stats_page_;
  }

  void setStatsPage(uint8_t page) {
    if (page < STATS_PAGE_COUNT) {
      stats_page_ = page;
    }
  }

  uint8_t statsPagesTotal() const {
    return stats_pages_total_;
  }

  void setStatsPages(uint8_t total) {
    stats_pages_total_ = total < 1 ? 1 : (total > STATS_PAGE_COUNT ? STATS_PAGE_COUNT : total);
    if (stats_page_ >= stats_pages_total_) {
      stats_page_ = 0;
    }
  }

  // Compatibility helper: true means at least 2 pages.
  void setStatsSecondPage(bool available) {
    setStatsPages(available ? 2 : 1);
  }

  uint8_t dashboardPage() const {
    return dashboard_page_;
  }

  void setDashboardPage(uint8_t page) {
    if (page < 2) {
      dashboard_page_ = page;
    }
  }

  uint8_t dashboardPagesTotal() const {
    return dashboard_pages_total_;
  }

  void setDashboardPages(uint8_t total) {
    dashboard_pages_total_ = total < 1 ? 1 : (total > 2 ? 2 : total);
    if (dashboard_page_ >= dashboard_pages_total_) {
      dashboard_page_ = 0;
    }
  }

  void next() {
    dashboard_page_ = 0;
    stats_page_ = 0; // every entry to the stats view starts on the first page
    mode_ = static_cast<DisplayMode>((static_cast<uint8_t>(mode_) + 1) % DISPLAY_MODE_COUNT);
  }

  // Feeds one raw sample (true = pin LOW). Returns true when the mode changed.
  bool update(bool raw_pressed, uint32_t now_ms) {
    if (!button_.update(raw_pressed, now_ms)) {
      return false;
    }
    next();
    return true;
  }

  // Like update(), with a long press in the diagnostics view. There a press does not change the
  // mode at once: a release before 2 s changes it (short press), a hold of 2 s or more returns
  // CALIBRATE and keeps the mode. In the other views every press changes the mode at once. A
  // button that is already down at the first call raises no event, so the press that woke the
  // board cannot start a calibration. In the spectrum view a short press returns RECAPTURE and
  // keeps the mode, and a hold of 2 s or more changes the mode. The press that woke the board
  // changes the mode through next(), so it never starts a capture. The climate chart and week chart
  // views work the same way: a short press selects the next sensor (NEXT_SENSOR) and keeps the mode. The
  // stats view works the same way while multiple pages are active: a short press selects the next
  // page (NEXT_PAGE). Without extra pages every press changes the mode at once.
  ButtonEvent updateWithLongPress(bool raw_pressed, uint32_t now_ms) {
    const bool edge = button_.update(raw_pressed, now_ms);
    if (edge) {
      const bool stats_pages = mode_ == DisplayMode::SENSOR_STATS && stats_pages_total_ > 1;
      const bool dash_pages = mode_ == DisplayMode::DASHBOARD && dashboard_pages_total_ > 1;
      if (mode_ != DisplayMode::SYSTEM_DIAGNOSTICS && mode_ != DisplayMode::AUDIO_SPECTRUM &&
          !isChartMode() && !stats_pages && !dash_pages) {
        next();
        return ButtonEvent::MODE_CHANGED;
      }
      long_press_.begin(now_ms);
    }
    switch (long_press_.update(button_.pressed(), now_ms)) {
      case LongPressDetector::Result::SHORT:
        if (mode_ == DisplayMode::AUDIO_SPECTRUM) {
          return ButtonEvent::RECAPTURE;
        }
        if (isChartMode()) {
          nextChartSensor();
          return ButtonEvent::NEXT_SENSOR;
        }
        if (mode_ == DisplayMode::DASHBOARD && dashboard_pages_total_ > 1) {
          dashboard_page_ = static_cast<uint8_t>((dashboard_page_ + 1) % dashboard_pages_total_);
          return ButtonEvent::NEXT_PAGE;
        }
        if (mode_ == DisplayMode::SENSOR_STATS && stats_pages_total_ > 1) {
          stats_page_ = static_cast<uint8_t>((stats_page_ + 1) % stats_pages_total_);
          return ButtonEvent::NEXT_PAGE;
        }
        next();
        return ButtonEvent::MODE_CHANGED;
      case LongPressDetector::Result::LONG:
        if (mode_ == DisplayMode::AUDIO_SPECTRUM || isChartMode() ||
            mode_ == DisplayMode::SENSOR_STATS ||
            (mode_ == DisplayMode::DASHBOARD && dashboard_pages_total_ > 1)) {
          next();
          return ButtonEvent::MODE_CHANGED;
        }
        return ButtonEvent::CALIBRATE;
      case LongPressDetector::Result::NONE:
      default:
        return ButtonEvent::NONE;
    }
  }

  // True while a press waits for its release or the long press limit. The caller keeps the board
  // awake meanwhile.
  bool pressPending() const {
    return long_press_.active();
  }

  // Drops a pending press, for example after a calibration that blocked the loop.
  void cancelPress() {
    long_press_.cancel();
  }

private:
  // The two chart views share the sensor and the key handling.
  bool isChartMode() const {
    return mode_ == DisplayMode::CLIMATE_CHART || mode_ == DisplayMode::WEEK_CHART;
  }

  ButtonDebouncer button_;
  LongPressDetector long_press_;
  DisplayMode mode_ = DisplayMode::DASHBOARD;
  uint8_t chart_sensor_ = 0;
  uint8_t dashboard_page_ = 0;
  uint8_t dashboard_pages_total_ = 1;
  uint8_t stats_page_ = 0;
  uint8_t stats_pages_total_ = 1;
};

} // namespace rlcd_panel
