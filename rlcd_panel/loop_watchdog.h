#pragma once

#include <stddef.h>
#include <stdint.h>

namespace rlcd_panel {

// Feed points of the task watchdog of the loop task. Each long step of the continuous loop feeds the watchdog at its
// own point, so a hung step is the only thing that lets the 60 s timeout run out.
enum class FeedPoint : uint8_t {
  LOOP_PASS = 0,    // start of each loop() pass
  CYCLE_START,      // start of runPeriodicCycle
  SCAN,             // wait loop of the wake cycle BLE scan
  SENSORS,          // after the scan, around the sensor refresh and the render
  NOISE_WINDOW,     // before and after the 5 s noise window
  LOG_WRITE,        // around the hourly SD write
  NTP_SYNC,         // before and after NTP SYNC (about 14 s)
  CONSOLE_SCAN,     // wait loop of the console command SCAN and the SELFTEST scan check
  SELFTEST,         // before each check of SELFTEST
  CONSOLE_OUTPUT,   // each write of a console reply (a long DUMP stays alive)
  COUNT
};

// Timeout and bookkeeping of the loop task watchdog. The firmware calls the ESP-IDF `esp_task_wdt_reset()` next to
// `feed()`; the host tests use the class without hardware. All time maths use the unsigned difference rule.
class LoopWatchdog {
public:
  static constexpr uint32_t TIMEOUT_S = 60;
  static constexpr uint32_t TIMEOUT_MS = TIMEOUT_S * 1000u;
  static constexpr size_t POINT_COUNT = static_cast<size_t>(FeedPoint::COUNT);

  // A step with a known worst case runs without a feed inside it only when the worst case stays below the timeout.
  static constexpr bool stepFits(uint32_t worst_case_ms) {
    return worst_case_ms < TIMEOUT_MS;
  }

  void feed(FeedPoint point, uint32_t now_ms) {
    const size_t index = static_cast<size_t>(point);
    if (index >= POINT_COUNT) {
      return;
    }
    if (counts_[index] < UINT32_MAX) {
      ++counts_[index];
    }
    last_feed_ms_ = now_ms;
    fed_ = true;
  }

  // Model of the hardware timer for the host tests: true when the time since the last feed reaches the timeout. The
  // firmware does not call it; the ESP-IDF task watchdog decides the real reset. Before the first feed it counts from 0.
  bool expired(uint32_t now_ms) const {
    return static_cast<uint32_t>(now_ms - last_feed_ms_) >= TIMEOUT_MS;
  }

  uint32_t feedCount(FeedPoint point) const {
    const size_t index = static_cast<size_t>(point);
    return index < POINT_COUNT ? counts_[index] : 0;
  }

  bool fed() const {
    return fed_;
  }

private:
  uint32_t counts_[POINT_COUNT] = {};
  uint32_t last_feed_ms_ = 0;
  bool fed_ = false;
};

} // namespace rlcd_panel
