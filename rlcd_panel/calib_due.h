#pragma once

#include <stddef.h>
#include <stdint.h>

#include "switchbot_ble.h"

namespace rlcd_panel {

// Calibration due badge bits (config.ini key calib_max_age_d). One bit for each tile: bit 0 is the onboard sensor,
// bits 1 to 10 are the registry slots. The firmware calculates the mask at each hourly write and after each
// calibration stamp (`CalibrationAge::dueMask`), not on each render. The `A` badge shows a set bit.
class CalibDue {
public:
  static constexpr uint8_t TILE_COUNT = 1 + MAX_SWITCHBOT_SENSORS;
  static constexpr uint16_t ALL_MASK = static_cast<uint16_t>((1u << TILE_COUNT) - 1u);

  static bool isSet(uint16_t bits, size_t tile) {
    return tile < TILE_COUNT && ((bits >> tile) & 1u) != 0;
  }
};

} // namespace rlcd_panel
