#pragma once

#include <stddef.h>
#include <stdint.h>
#include <string.h>
#include <algorithm>
#include <utility>

namespace rlcd_panel {

// SwitchBot BLE Company ID (0x0969, little-endian bytes: 0x69, 0x09)
constexpr uint16_t SWITCHBOT_COMPANY_ID = 0x0969;
// SwitchBot BLE Service Data UUID (0xFD3D)
constexpr uint16_t SWITCHBOT_SERVICE_UUID = 0xFD3D;
// Device types in the first Service Data byte of the SwitchBot Meter and Meter Plus.
constexpr uint8_t SWITCHBOT_METER_TYPE = 0x54;
constexpr uint8_t SWITCHBOT_METER_PLUS_TYPE = 0x69;

// Packet format of a decoded advertisement. WOIO is the Manufacturer Data of a WoIOSensor, METER the
// Service Data of a Meter or Meter Plus.
enum class BleFormat : uint8_t { WOIO = 0, METER = 1, BTHOME = 2, ATC = 3, THERMOPRO = 4 };
constexpr size_t BLE_FORMAT_COUNT = 5;

// Compact 2-to-4 character badge for display on LCD tiles (e.g. "TP", "SB", "BTH", "ATC").
inline const char* formatBadge(BleFormat format) {
  switch (format) {
    case BleFormat::WOIO: return "SB";
    case BleFormat::METER: return "SB";
    case BleFormat::BTHOME: return "BTH";
    case BleFormat::ATC: return "ATC";
    case BleFormat::THERMOPRO: return "TP";
    default: return "??";
  }
}

constexpr size_t MAX_SWITCHBOT_SENSORS = 10;
// A sensor is stale when no packet arrived for 30 minutes.
constexpr uint32_t SENSOR_STALE_TIMEOUT_MS = 1800000;

struct SwitchBotReading {
  bool valid = false;
  uint8_t mac[6] = {0, 0, 0, 0, 0, 0};
  float temperature_c = 0.0f;
  uint8_t humidity_pct = 0;
  int8_t battery_pct = -1; // -1 if not present in the packet
  bool fahrenheit_mode = false;
  int8_t rssi = 0; // dBm of the last valid advertisement
  uint32_t updated_ms = 0;
  uint32_t packet_count = 0; // advertisements received from this sensor since power-on
  BleFormat format = BleFormat::WOIO;

  // Unsigned subtraction keeps the result correct when millis() wraps around.
  bool isStale(uint32_t now_ms, uint32_t timeout_ms = SENSOR_STALE_TIMEOUT_MS) const {
    return valid && (now_ms - updated_ms) > timeout_ms;
  }
};

// Release rule of a silent slot: true when a valid reading is at least `timeout_ms` old. `timeout_ms` 0 never
// releases. Unsigned subtraction keeps the result correct when the 32-bit clock wraps around.
inline bool slotExpired(const SwitchBotReading& r, uint32_t now_ms, uint32_t timeout_ms) {
  return timeout_ms != 0 && r.valid && (now_ms - r.updated_ms) >= timeout_ms;
}

class SwitchBotBleParser {
public:
  // Clamps a dBm value from the BLE stack to the int8_t range of the registry.
  static int8_t clampRssi(int dbm) {
    return static_cast<int8_t>(dbm < -128 ? -128 : (dbm > 127 ? 127 : dbm));
  }

  // Decode Manufacturer Specific Data buffer starting with the 2-byte little-endian Company ID (0x69, 0x09)
  // followed by the 11+ byte WoIOSensor payload:
  //   Payload[0..5]: Device MAC (6 bytes)
  //   Payload[8]:    Decimal temperature in low nibble (bits 3..0, 0.1 C steps)
  //   Payload[9]:    Bit 7 = sign (1 = positive, 0 = negative), Bits 6..0 = integer temperature (C)
  //   Payload[10]:   Bit 7 = unit flag (0 = C, 1 = F), Bits 6..0 = relative humidity (0..100%)
  static bool parseManufacturerData(
      const uint8_t* data,
      size_t len,
      SwitchBotReading& out) {
    out = SwitchBotReading{};
    if (data == nullptr || len < 13) {
      return false;
    }

    const uint16_t company_id =
        static_cast<uint16_t>(data[0]) | (static_cast<uint16_t>(data[1]) << 8);
    if (company_id != SWITCHBOT_COMPANY_ID) {
      return false;
    }

    const uint8_t* payload = data + 2;
    const uint8_t frac_part = payload[8] & 0x0F;
    if (frac_part > 9) {
      return false;
    }

    const bool is_positive = (payload[9] & 0x80) != 0;
    const uint8_t int_part = payload[9] & 0x7F;
    const uint8_t humidity = payload[10] & 0x7F;
    if (humidity > 100) {
      return false;
    }

    float temp = static_cast<float>(int_part) + (static_cast<float>(frac_part) * 0.1f);
    if (!is_positive && (int_part != 0 || frac_part != 0)) {
      temp = -temp;
    }

    memcpy(out.mac, payload, 6);
    out.temperature_c = temp;
    out.humidity_pct = humidity;
    out.fahrenheit_mode = (payload[10] & 0x80) != 0;
    out.valid = true;
    return true;
  }

  // Decode optional SwitchBot Service Data payload (UUID 0xFD3D, after UUID bytes):
  //   ServicePayload[0]: Device type (e.g. 0x77 / 'w' for WoIOSensor or 0x69 / 'i')
  //   ServicePayload[2]: Bits 6..0 = Battery percentage (0..100%)
  static bool parseServiceDataBattery(
      uint16_t service_uuid,
      const uint8_t* service_payload,
      size_t len,
      int8_t& out_battery_pct) {
    if (service_uuid != SWITCHBOT_SERVICE_UUID || service_payload == nullptr || len < 3) {
      return false;
    }
    const uint8_t batt = service_payload[2] & 0x7F;
    if (batt > 100) {
      return false;
    }
    out_battery_pct = static_cast<int8_t>(batt);
    return true;
  }

  // Decode the 6-byte Service Data (UUID 0xFD3D) of the SwitchBot Meter (0x54) and Meter Plus (0x69):
  //   ServicePayload[0]: Device type
  //   ServicePayload[2]: Bits 6..0 = Battery percentage (0..100%)
  //   ServicePayload[3]: Bits 3..0 = tenths of the temperature
  //   ServicePayload[4]: Bit 7 = sign (1 = positive, 0 = negative), Bits 6..0 = whole degrees (C)
  //   ServicePayload[5]: Bit 7 = unit flag (0 = C, 1 = F), Bits 6..0 = relative humidity (0..100%)
  // The packet carries no MAC address, so the caller passes the BLE address (6 bytes).
  static bool parseServiceDataReading(
      uint16_t service_uuid,
      const uint8_t* service_payload,
      size_t len,
      const uint8_t* mac,
      SwitchBotReading& out) {
    out = SwitchBotReading{};
    if (service_uuid != SWITCHBOT_SERVICE_UUID || service_payload == nullptr || mac == nullptr ||
        len != 6) {
      return false;
    }
    if (service_payload[0] != SWITCHBOT_METER_TYPE &&
        service_payload[0] != SWITCHBOT_METER_PLUS_TYPE) {
      return false;
    }

    const uint8_t batt = service_payload[2] & 0x7F;
    const uint8_t frac_part = service_payload[3] & 0x0F;
    const bool is_positive = (service_payload[4] & 0x80) != 0;
    const uint8_t int_part = service_payload[4] & 0x7F;
    const uint8_t humidity = service_payload[5] & 0x7F;
    if (batt > 100 || frac_part > 9 || humidity > 100) {
      return false;
    }

    float temp = static_cast<float>(int_part) + (static_cast<float>(frac_part) * 0.1f);
    if (!is_positive && (int_part != 0 || frac_part != 0)) {
      temp = -temp;
    }

    memcpy(out.mac, mac, 6);
    out.temperature_c = temp;
    out.humidity_pct = humidity;
    out.battery_pct = static_cast<int8_t>(batt);
    out.fahrenheit_mode = (service_payload[5] & 0x80) != 0;
    out.valid = true;
    return true;
  }

  // Combine the Manufacturer Data and the Service Data of one advertisement. Valid Manufacturer Data
  // (WoIOSensor) wins for temperature and humidity; the Service Data then gives the battery only.
  // Without valid Manufacturer Data, the Service Data of a Meter or Meter Plus gives all values and
  // the BLE address gives the MAC. Pass nullptr or 0 for a missing part.
  static bool parseAdvertisement(
      const uint8_t* mfg_data,
      size_t mfg_len,
      const uint8_t* service_payload,
      size_t service_len,
      const uint8_t* ble_mac,
      SwitchBotReading& out) {
    if (parseManufacturerData(mfg_data, mfg_len, out)) {
      int8_t battery_pct = -1;
      if (parseServiceDataBattery(SWITCHBOT_SERVICE_UUID, service_payload, service_len, battery_pct)) {
        out.battery_pct = battery_pct;
      }
      return true;
    }
    return parseServiceDataReading(SWITCHBOT_SERVICE_UUID, service_payload, service_len, ble_mac, out);
  }
};

// Packets the registry rejected during the current scan. The registry rejects a packet when no slot is
// free, when each free slot has a fixed MAC of another sensor, or when slot_auto_assign is 0 and no slot
// is fixed to the MAC. Each counter stops at 65535. This is
// no persistent state: resetRejects() clears it at the start of each scan.
struct BleRejectStats {
  uint16_t by_format[BLE_FORMAT_COUNT] = {0, 0, 0, 0, 0};
  uint16_t unassigned = 0; // rejects of a new MAC while slot_auto_assign is 0 (also counted in by_format)
  uint16_t jumps = 0;      // pending packets of a large reading jump that JumpGuard dropped (not in by_format)
  uint8_t last_mac[6] = {0, 0, 0, 0, 0, 0};
  bool has_last = false;

  uint32_t total() const {
    uint32_t sum = 0;
    for (size_t i = 0; i < BLE_FORMAT_COUNT; ++i) {
      sum += by_format[i];
    }
    return sum;
  }
};

// Reason why the registry rejected a packet. NONE marks an unused RejectLog entry. SLOT_OFF is the reason
// "DISABLED" in the REJECTS reply; the Arduino core defines the macro DISABLED, so the enum cannot use the name.
enum class RejectReason : uint8_t { NONE = 0, FULL = 1, UNASSIGNED = 2, SLOT_OFF = 3, JUMP = 4, WEAK = 5 };

// The MACs of the rejected packets of the current scan with the reason. Each MAC has one entry; a further
// packet of the MAC raises the count (saturates at 255) and keeps the first reason. A ninth MAC raises
// `dropped` (saturates at 255). SwitchBotRegistry::resetRejects() clears it at the start of each scan;
// PersistentState keeps a copy of the last scan (81 bytes: 10 bytes per entry plus `dropped`). Each entry keeps
// the strongest RSSI (dBm, `int8`) of its packets; 0 means no value.
struct RejectLog {
  static constexpr size_t CAPACITY = 8;
  static constexpr size_t ENTRY_SIZE = 10; // MAC 6, format 1, reason 1, count 1, rssi 1
  static constexpr size_t SERIALIZED_SIZE = CAPACITY * ENTRY_SIZE + 1;

  struct Entry {
    uint8_t mac[6] = {0, 0, 0, 0, 0, 0};
    BleFormat format = BleFormat::WOIO;
    RejectReason reason = RejectReason::NONE;
    uint8_t count = 0;
    int8_t rssi = 0; // strongest dBm of the packets of the MAC
  };

  Entry entries[CAPACITY];
  uint8_t dropped = 0;

  // 0 dBm means no value. A value above 0 dBm cannot occur on air and counts as 0, so the RTC restore never
  // rejects the log. A real value replaces 0 and a stronger value replaces a weaker one.
  void record(const uint8_t* mac, BleFormat format, RejectReason reason, int8_t rssi = 0) {
    if (rssi > 0) {
      rssi = 0;
    }
    for (size_t i = 0; i < CAPACITY; ++i) {
      if (entries[i].reason == RejectReason::NONE) {
        memcpy(entries[i].mac, mac, 6);
        entries[i].format = format;
        entries[i].reason = reason;
        entries[i].count = 1;
        entries[i].rssi = rssi;
        return;
      }
      if (memcmp(entries[i].mac, mac, 6) == 0) {
        if (entries[i].count < UINT8_MAX) {
          ++entries[i].count;
        }
        if (rssi != 0 && (entries[i].rssi == 0 || rssi > entries[i].rssi)) {
          entries[i].rssi = rssi; // a stronger packet replaces the value
        }
        return;
      }
    }
    if (dropped < UINT8_MAX) {
      ++dropped;
    }
  }

  size_t size() const {
    size_t n = 0;
    while (n < CAPACITY && entries[n].reason != RejectReason::NONE) {
      ++n;
    }
    return n;
  }

  void serialize(uint8_t* out) const {
    size_t pos = 0;
    for (const Entry& e : entries) {
      memcpy(out + pos, e.mac, 6);
      pos += 6;
      out[pos++] = static_cast<uint8_t>(e.format);
      out[pos++] = static_cast<uint8_t>(e.reason);
      out[pos++] = e.count;
      out[pos++] = static_cast<uint8_t>(e.rssi);
    }
    out[pos] = dropped;
  }

  // Rejects a reason above WEAK, a format outside the known ones, a used entry with count 0, an RSSI above 0 dBm, an unused
  // entry with other bytes (also a stray RSSI byte), a used entry after an unused one, a repeated MAC and `dropped` while an entry is free.
  bool restore(const uint8_t* data) {
    RejectLog next;
    bool gap = false;
    for (size_t i = 0; i < CAPACITY; ++i) {
      const uint8_t* e = data + i * ENTRY_SIZE;
      const uint8_t format = e[6];
      const uint8_t reason = e[7];
      const uint8_t count = e[8];
      const int8_t rssi = static_cast<int8_t>(e[9]);
      if (reason > static_cast<uint8_t>(RejectReason::WEAK)) {
        return false;
      }
      if (reason == 0) {
        for (size_t b = 0; b < ENTRY_SIZE; ++b) {
          if (e[b] != 0) {
            return false;
          }
        }
        gap = true;
        continue;
      }
      if (gap || count == 0 || rssi > 0 || format >= BLE_FORMAT_COUNT) {
        return false;
      }
      for (size_t j = 0; j < i; ++j) {
        if (memcmp(next.entries[j].mac, e, 6) == 0) {
          return false; // one entry per MAC
        }
      }
      memcpy(next.entries[i].mac, e, 6);
      next.entries[i].format = static_cast<BleFormat>(format);
      next.entries[i].reason = static_cast<RejectReason>(reason);
      next.entries[i].count = count;
      next.entries[i].rssi = rssi;
    }
    next.dropped = data[CAPACITY * ENTRY_SIZE];
    if (next.dropped != 0 && next.size() != CAPACITY) {
      return false;
    }
    *this = next;
    return true;
  }
};

// Confirmation of a large reading jump. A packet that differs from a stored reading younger than 10 minutes
// by more than the limits (default 8.0 C and 25 %RH, keys jump_limit_c and jump_limit_rh; a limit of 0 turns
// its check off, both 0 turn the guard off) stays pending. A second packet of the same MAC within 1.0 C and
// 5 %RH of the pending packet confirms the change. A packet near the stored reading drops the pending
// packet. No persistent state: SwitchBotRegistry::endScan() drops each pending packet. A held packet keeps
// updated_ms unchanged, so a jump that lasts across scans passes only after the stored reading is 10 minutes
// old: a wake interval above 600 s turns the guard off.
struct JumpGuard {
  static constexpr uint32_t MAX_AGE_MS = 600000;
  static constexpr float JUMP_TEMP_C = 8.0f;  // default limit
  static constexpr int JUMP_RH_PCT = 25;      // default limit
  static constexpr float CONFIRM_TEMP_C = 1.0f;
  static constexpr int CONFIRM_RH_PCT = 5;

  static float absf(float v) {
    return v < 0.0f ? -v : v;
  }

  static int absDiff(uint8_t a, uint8_t b) {
    return a > b ? a - b : b - a;
  }

  // True when `fresh` is a large jump from the stored reading `stored`.
  // A limit of 0 turns its check off.
  static bool isJump(const SwitchBotReading& stored, const SwitchBotReading& fresh,
                     float temp_limit_c = JUMP_TEMP_C, int rh_limit_pct = JUMP_RH_PCT) {
    if (!stored.valid || (fresh.updated_ms - stored.updated_ms) >= MAX_AGE_MS) {
      return false;
    }
    return (temp_limit_c > 0.0f && absf(fresh.temperature_c - stored.temperature_c) > temp_limit_c) ||
           (rh_limit_pct > 0 && absDiff(fresh.humidity_pct, stored.humidity_pct) > rh_limit_pct);
  }

  static bool confirms(const SwitchBotReading& pending, const SwitchBotReading& fresh) {
    return absf(fresh.temperature_c - pending.temperature_c) <= CONFIRM_TEMP_C &&
           absDiff(fresh.humidity_pct, pending.humidity_pct) <= CONFIRM_RH_PCT;
  }
};

class SwitchBotRegistry {
public:
  // Fixes a slot to one MAC (nullptr or an all-zero MAC removes the fix). A fixed slot accepts packets
  // of this MAC only; an unfixed slot never accepts a MAC that another slot has fixed. This does not
  // touch the stored reading: the caller clears a slot whose MAC changed (see clearSlot()).
  void setFixedMac(size_t index, const uint8_t* mac) {
    if (index >= MAX_SWITCHBOT_SENSORS) {
      return;
    }
    fixed_[index] = mac != nullptr && !isZeroMac(mac);
    if (fixed_[index]) {
      memcpy(fixed_mac_[index], mac, 6);
    } else {
      memset(fixed_mac_[index], 0, 6);
    }
  }

  // With false (slot_auto_assign=0) a MAC that no slot holds or has fixed is rejected and counted as
  // unassigned. A slot that already holds the MAC keeps its updates. Default true.
  void setAutoAssign(bool enabled) {
    auto_assign_ = enabled;
  }

  bool autoAssign() const {
    return auto_assign_;
  }

  // A new MAC with an RSSI below this value (dBm) gets no free slot in step 3 and counts as WEAK.
  // 0 is off. Updates of a slot that holds the MAC and fixed MAC slots ignore it.
  void setMinAssignRssi(int8_t dbm) {
    min_assign_rssi_ = dbm;
  }

  int8_t minAssignRssi() const {
    return min_assign_rssi_;
  }

  // JumpGuard limits (keys jump_limit_c and jump_limit_rh). A limit of 0 turns its check off, both 0 turn the
  // guard off. No persistent state: the config holds the values.
  void setJumpLimits(float temp_c, uint8_t rh_pct) {
    jump_temp_c_ = temp_c;
    jump_rh_pct_ = rh_pct;
  }

  bool isFixed(size_t index) const {
    return index < MAX_SWITCHBOT_SENSORS && fixed_[index];
  }

  void setSlotEnabled(size_t index, bool enabled) {
    if (index >= MAX_SWITCHBOT_SENSORS) {
      return;
    }
    if (enabled) {
      enabled_mask_ = static_cast<uint16_t>(enabled_mask_ | (1u << index));
    } else {
      enabled_mask_ = static_cast<uint16_t>(enabled_mask_ & ~(1u << index));
      slots_[index] = SwitchBotReading{};
      assigned_[index] = false;
      jumped_[index] = false;
    }
  }

  bool isSlotEnabled(size_t index) const {
    return index < MAX_SWITCHBOT_SENSORS && ((enabled_mask_ & (1u << index)) != 0);
  }

  const uint8_t* fixedMac(size_t index) const {
    return isFixed(index) ? fixed_mac_[index] : nullptr;
  }

  // Reports and clears the new MAC of slot `index` since the last call: true when a packet from a MAC
  // that no slot held took the slot. `format` is the format of that packet. No persistent state.
  bool takeAssigned(size_t index, BleFormat& format) {
    if (index >= MAX_SWITCHBOT_SENSORS || !assigned_[index]) {
      return false;
    }
    assigned_[index] = false;
    format = assigned_format_[index];
    return true;
  }

  // Reports and clears the dropped jump of slot `index` since the last call: true when JumpGuard dropped
  // at least one packet of the slot (one flag for each slot, so two drops give one report). clearSlot and a
  // disabled slot also clear the flag. No persistent state.
  bool takeJumped(size_t index) {
    if (index >= MAX_SWITCHBOT_SENSORS || !jumped_[index]) {
      return false;
    }
    jumped_[index] = false;
    return true;
  }

  void clearSlot(size_t index) {
    if (index < MAX_SWITCHBOT_SENSORS) {
      slots_[index] = SwitchBotReading{};
      assigned_[index] = false;
      jumped_[index] = false;
      pending_valid_[index] = false;
    }
  }

  // Swaps the readings of slots `a` and `b` with their jump and JumpGuard state (console SLOT SWAP). The assign
  // flags of both slots drop: the caller records SLOT_ASSIGN itself. The caller refuses a fixed MAC slot and a
  // disabled slot first. False for an equal or out-of-range index.
  bool swapSlots(size_t a, size_t b) {
    if (a >= MAX_SWITCHBOT_SENSORS || b >= MAX_SWITCHBOT_SENSORS || a == b) {
      return false;
    }
    std::swap(slots_[a], slots_[b]);
    assigned_[a] = assigned_[b] = false;
    std::swap(jumped_[a], jumped_[b]);
    std::swap(pending_[a], pending_[b]);
    std::swap(pending_valid_[a], pending_valid_[b]);
    return true;
  }

  // Call at the end of each BLE scan: drops each pending packet of JumpGuard and counts it in
  // BleRejectStats::jumps.
  void endScan() {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (pending_valid_[i]) {
        pending_valid_[i] = false;
        countJump(i);
      }
    }
  }

  // True when JumpGuard holds a pending packet for slot `index`.
  bool hasPending(size_t index) const {
    return index < MAX_SWITCHBOT_SENSORS && pending_valid_[index];
  }

  // True when every stored reading obeys the fixed MACs: a fixed slot holds its own MAC only, and
  // no unfixed slot holds a MAC that another slot has fixed.
  bool consistent() const {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (slots_[i].valid && (!isSlotEnabled(i) || !accepts(i, slots_[i].mac))) {
        return false;
      }
    }
    return true;
  }

  // Stores one packet. `format` only feeds the reject counters of the current scan. A false result
  // for a valid reading counts as a reject and leaves the slots unchanged.
  bool upsert(const SwitchBotReading& reading, BleFormat format = BleFormat::WOIO) {
    if (!reading.valid) {
      return false;
    }

    // 1. Update existing sensor slot with matching MAC
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (isSlotEnabled(i) && slots_[i].valid && memcmp(slots_[i].mac, reading.mac, 6) == 0) {
        if (JumpGuard::isJump(slots_[i], reading, jump_temp_c_, jump_rh_pct_)) {
          if (pending_valid_[i] && JumpGuard::confirms(pending_[i], reading)) {
            pending_valid_[i] = false;
          } else {
            pending_[i] = reading;
            pending_valid_[i] = true;
            return false; // held, not a reject
          }
        } else if (pending_valid_[i]) {
          pending_valid_[i] = false;
          countJump(i);
        }
        int8_t prev_battery = slots_[i].battery_pct;
        const uint32_t prev_count = slots_[i].packet_count;
        slots_[i] = reading;
        slots_[i].format = format;
        slots_[i].packet_count = prev_count + 1;
        if (slots_[i].battery_pct < 0 && prev_battery >= 0) {
          slots_[i].battery_pct = prev_battery;
        }
        return true;
      }
    }

    // 2. A slot that is fixed to this MAC takes it, also when an earlier slot is free.
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (isSlotEnabled(i) && fixed_[i] && memcmp(fixed_mac_[i], reading.mac, 6) == 0) {
        slots_[i] = reading;
        slots_[i].format = format;
        slots_[i].packet_count = 1;
        markAssigned(i, format);
        return true;
      }
    }

    // 3. Allocate the first free unfixed slot, unless another slot has fixed this MAC.
    // With slot_auto_assign=0 only step 2 may take a new MAC.
    const bool weak = auto_assign_ && min_assign_rssi_ != 0 && reading.rssi < min_assign_rssi_;
    for (size_t i = 0; auto_assign_ && !weak && i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (isSlotEnabled(i) && !slots_[i].valid && accepts(i, reading.mac)) {
        slots_[i] = reading;
        slots_[i].format = format;
        slots_[i].packet_count = 1;
        markAssigned(i, format);
        return true;
      }
    }

    uint16_t& count = rejects_.by_format[static_cast<size_t>(format) < BLE_FORMAT_COUNT ? static_cast<size_t>(format) : 0];
    if (count < UINT16_MAX) {
      ++count;
    }
    if (!auto_assign_ && rejects_.unassigned < UINT16_MAX) {
      ++rejects_.unassigned;
    }
    RejectReason reason = auto_assign_ ? RejectReason::FULL : RejectReason::UNASSIGNED;
    if (weak && hasFreeUnfixedSlot(reading.mac)) {
      reason = RejectReason::WEAK;
    }
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (!isSlotEnabled(i) && fixed_[i] && memcmp(fixed_mac_[i], reading.mac, 6) == 0) {
        reason = RejectReason::SLOT_OFF;
      }
    }
    reject_log_.record(reading.mac, format, reason, reading.rssi);
    memcpy(rejects_.last_mac, reading.mac, 6);
    rejects_.has_last = true;
    return false;
  }

  const BleRejectStats& rejects() const {
    return rejects_;
  }

  // Call at the start of each scan.
  void resetRejects() {
    rejects_ = BleRejectStats{};
    reject_log_ = RejectLog{};
  }

  const RejectLog& rejectLog() const {
    return reject_log_;
  }

  const SwitchBotReading& slot(size_t index) const {
    static const SwitchBotReading kEmptyReading{};
    if (index >= MAX_SWITCHBOT_SENSORS) {
      return kEmptyReading;
    }
    return slots_[index];
  }

  // Restores one slot from persisted state. Rejects invalid readings, MACs held by another slot and MACs the fixed MACs forbid.
  bool restoreSlot(size_t index, const SwitchBotReading& reading) {
    if (index >= MAX_SWITCHBOT_SENSORS || !reading.valid || !accepts(index, reading.mac)) {
      return false;
    }
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (i != index && slots_[i].valid && memcmp(slots_[i].mac, reading.mac, 6) == 0) {
        return false;
      }
    }
    slots_[index] = reading;
    pending_valid_[index] = false;
    return true;
  }

  // Maps the `updated_ms` stamp of each valid slot through `f` (state checkpoint restore).
  template <typename F>
  void remapStamps(F f) {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (slots_[i].valid) {
        slots_[i].updated_ms = f(slots_[i].updated_ms);
      }
    }
  }

  // True when one valid slot of `slots` is stale. An empty slot never counts: a sensor that was
  // never seen cannot drop out.
  static bool anyStale(const SwitchBotReading* slots, size_t count, uint32_t now_ms,
                       uint32_t stale_timeout_ms = SENSOR_STALE_TIMEOUT_MS) {
    for (size_t i = 0; slots != nullptr && i < count; ++i) {
      if (slots[i].isStale(now_ms, stale_timeout_ms)) {
        return true;
      }
    }
    return false;
  }

  // Copy of the registry with a per-slot offset added to the decoded values. The stored registry keeps
  // the raw readings, so the RTC state never applies an offset twice. The humidity is rounded and
  // clamped to 0..100 %RH. The humidity is first multiplied by the gain (null means 1). A null array means no offset and no gain; an empty slot stays empty.
  SwitchBotRegistry calibrated(const float* temp_offset_c, const float* rh_offset_pct,
                               const float* rh_gain = nullptr) const {
    SwitchBotRegistry out = *this;
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      SwitchBotReading& r = out.slots_[i];
      if (!r.valid) {
        continue;
      }
      if (temp_offset_c != nullptr) {
        r.temperature_c += temp_offset_c[i];
      }
      if (rh_offset_pct != nullptr || rh_gain != nullptr) {
        const float gain = rh_gain != nullptr ? rh_gain[i] : 1.0f;
        const float offset = rh_offset_pct != nullptr ? rh_offset_pct[i] : 0.0f;
        const float rh = static_cast<float>(r.humidity_pct) * gain + offset;
        r.humidity_pct = rh <= 0.0f ? 0 : (rh >= 100.0f ? 100 : static_cast<uint8_t>(rh + 0.5f));
      }
    }
    return out;
  }

  size_t activeCount() const {
    size_t count = 0;
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (slots_[i].valid) {
        ++count;
      }
    }
    return count;
  }

private:
  static bool isZeroMac(const uint8_t* mac) {
    for (size_t i = 0; i < 6; ++i) {
      if (mac[i] != 0) {
        return false;
      }
    }
    return true;
  }

  // True when slot `index` may hold `mac`: its own fixed MAC only, or, without a fixed MAC, any MAC
  // that no other slot has fixed.
  bool accepts(size_t index, const uint8_t* mac) const {
    if (!isSlotEnabled(index)) {
      return false;
    }
    if (fixed_[index]) {
      return memcmp(fixed_mac_[index], mac, 6) == 0;
    }
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (i != index && fixed_[i] && memcmp(fixed_mac_[i], mac, 6) == 0) {
        return false;
      }
    }
    return true;
  }

  // True when step 3 of upsert would give `mac` a slot without the RSSI limit.
  bool hasFreeUnfixedSlot(const uint8_t* mac) const {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if (isSlotEnabled(i) && !slots_[i].valid && accepts(i, mac)) {
        return true;
      }
    }
    return false;
  }

  void countJump(size_t index) {
    if (rejects_.jumps < UINT16_MAX) {
      ++rejects_.jumps;
    }
    reject_log_.record(pending_[index].mac, slots_[index].format, RejectReason::JUMP, pending_[index].rssi);
    jumped_[index] = true;
  }

  void markAssigned(size_t index, BleFormat format) {
    assigned_[index] = true;
    assigned_format_[index] = format;
  }

  SwitchBotReading slots_[MAX_SWITCHBOT_SENSORS];
  bool assigned_[MAX_SWITCHBOT_SENSORS] = {};
  bool jumped_[MAX_SWITCHBOT_SENSORS] = {};
  SwitchBotReading pending_[MAX_SWITCHBOT_SENSORS];
  bool pending_valid_[MAX_SWITCHBOT_SENSORS] = {};
  BleFormat assigned_format_[MAX_SWITCHBOT_SENSORS] = {BleFormat::WOIO, BleFormat::WOIO, BleFormat::WOIO, BleFormat::WOIO, BleFormat::WOIO};
  bool fixed_[MAX_SWITCHBOT_SENSORS] = {};
  uint8_t fixed_mac_[MAX_SWITCHBOT_SENSORS][6] = {};
  BleRejectStats rejects_;
  RejectLog reject_log_;
  bool auto_assign_ = true;
  int8_t min_assign_rssi_ = 0;
  float jump_temp_c_ = JumpGuard::JUMP_TEMP_C;
  uint8_t jump_rh_pct_ = JumpGuard::JUMP_RH_PCT;
  uint16_t enabled_mask_ = 0x03FF;
};

// Reception rate of each registry slot over the last 24 BLE scans. Bit 0 of a mask is the newest scan; a set
// bit means the slot got a valid packet in that scan. `scans` counts the scans since the slot took its
// sensor (stops at 24), so a young slot reports N/3 instead of N/24. An empty slot keeps mask 0 and
// count 0. Lives in the RTC state; a power-on clears it.
class ReceptionHistory {
public:
  static constexpr uint8_t WINDOW = 24;
  static constexpr uint32_t MASK_BITS = 0xFFFFFFu;
  static constexpr size_t MASK_BLOCK_SIZE = MAX_SWITCHBOT_SENSORS * (3 + 1);
  static constexpr size_t RSSI_BLOCK_SIZE = MAX_SWITCHBOT_SENSORS * WINDOW;
  // Mask block first (3 bytes mask, 1 byte count for each slot), then 24 int8 RSSI values for each slot (age 0 newest).
  static constexpr size_t SERIALIZED_SIZE = MASK_BLOCK_SIZE + RSSI_BLOCK_SIZE;

  // Call once after each BLE scan. `packets_before` holds the packet_count of each slot from before the
  // scan: a higher count in `registry` means the slot got a valid packet. An empty slot is cleared.
  void recordScan(const SwitchBotRegistry& registry, const uint32_t* packets_before) {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      const SwitchBotReading& r = registry.slot(i);
      if (!r.valid) {
        clear(i);
        continue;
      }
      const bool got = packets_before == nullptr || r.packet_count != packets_before[i];
      masks_[i] = ((masks_[i] << 1) | (got ? 1u : 0u)) & MASK_BITS;
      for (size_t k = WINDOW - 1; k > 0; --k) {
        rssi_[i][k] = rssi_[i][k - 1];
      }
      // A received scan stores the slot RSSI; a reading above 0 dBm is no valid RSSI and is stored as 0 (a stored 0 of
      // a received scan counts as 0 dBm in rssiStats).
      rssi_[i][0] = got ? (r.rssi > 0 ? static_cast<int8_t>(0) : r.rssi) : static_cast<int8_t>(0);
      if (scans_[i] < WINDOW) {
        ++scans_[i];
      }
    }
  }

  void clear(size_t index) {
    if (index < MAX_SWITCHBOT_SENSORS) {
      masks_[index] = 0;
      scans_[index] = 0;
      memset(rssi_[index], 0, WINDOW);
    }
  }

  // Swaps the mask and the scan count of two slots (console SLOT SWAP). An equal or bad index changes nothing.
  void swap(size_t a, size_t b) {
    if (a < MAX_SWITCHBOT_SENSORS && b < MAX_SWITCHBOT_SENSORS) {
      std::swap(masks_[a], masks_[b]);
      std::swap(scans_[a], scans_[b]);
      std::swap_ranges(rssi_[a], rssi_[a] + WINDOW, rssi_[b]);
    }
  }

  uint32_t mask(size_t index) const { return index < MAX_SWITCHBOT_SENSORS ? masks_[index] : 0; }
  uint8_t scans(size_t index) const { return index < MAX_SWITCHBOT_SENSORS ? scans_[index] : 0; }

  // Scans with a packet in the active window.
  uint8_t received(size_t index) const {
    return static_cast<uint8_t>(__builtin_popcount(mask(index)));
  }

  // Restores one slot. Rejects a count above 24 and mask bits outside the counted window.
  bool restore(size_t index, uint32_t mask, uint8_t scans) {
    if (index >= MAX_SWITCHBOT_SENSORS || scans > WINDOW || (mask & ~MASK_BITS) != 0 ||
        (scans < WINDOW && (mask >> scans) != 0)) {
      return false;
    }
    masks_[index] = mask;
    scans_[index] = scans;
    return true;
  }

  // True when the scan `age` scans ago is inside the counted window and had a packet.
  bool receivedAt(size_t index, size_t age) const {
    return index < MAX_SWITCHBOT_SENSORS && age < scans_[index] && ((masks_[index] >> age) & 1u) != 0;
  }

  // RSSI (dBm) of the scan `age` scans ago (0 newest); 0 for a missed scan, an uncounted scan and a bad index.
  int8_t rssi(size_t index, size_t age) const {
    return index < MAX_SWITCHBOT_SENSORS && age < WINDOW ? rssi_[index][age] : static_cast<int8_t>(0);
  }

  // Minimum, rounded mean and maximum RSSI over the received scans of the counted window. Returns false without a
  // received scan. The mean counts received scans only (a missed scan is no value).
  bool rssiStats(size_t index, int8_t& min_dbm, int8_t& mean_dbm, int8_t& max_dbm) const {
    const uint8_t n = scans(index);
    int sum = 0;
    int count = 0;
    int lo = 0;
    int hi = 0;
    for (uint8_t age = 0; age < n; ++age) {
      if (!receivedAt(index, age)) {
        continue;
      }
      const int v = rssi_[index][age];
      lo = count == 0 || v < lo ? v : lo;
      hi = count == 0 || v > hi ? v : hi;
      sum += v;
      ++count;
    }
    if (count == 0) {
      return false;
    }
    const int half = count / 2;
    const int mean = sum >= 0 ? (sum + half) / count : -((-sum + half) / count);
    min_dbm = static_cast<int8_t>(lo);
    mean_dbm = static_cast<int8_t>(mean);
    max_dbm = static_cast<int8_t>(hi);
    return true;
  }

  // Restores the RSSI values of one slot (age 0 newest, WINDOW values). Call after restore() of the mask. Rejects a
  // value above 0 dBm, a non-zero value for a missed scan and a non-zero value beyond the counted scans.
  bool restoreRssi(size_t index, const int8_t* values) {
    if (index >= MAX_SWITCHBOT_SENSORS || values == nullptr) {
      return false;
    }
    for (uint8_t age = 0; age < WINDOW; ++age) {
      if (values[age] > 0 || (!receivedAt(index, age) && values[age] != 0)) {
        return false;
      }
    }
    memcpy(rssi_[index], values, WINDOW);
    return true;
  }

private:
  uint32_t masks_[MAX_SWITCHBOT_SENSORS] = {};
  uint8_t scans_[MAX_SWITCHBOT_SENSORS] = {};
  int8_t rssi_[MAX_SWITCHBOT_SENSORS][WINDOW] = {};
};

// Result list of the console command SCAN: one entry for each MAC that sent a decoded packet during
// one scan. A second packet of a known MAC replaces the entry only with a stronger RSSI (equal RSSI
// keeps the first). Packets of a 17th and further MAC find no entry: each one raises dropped() (stops
// at 65535). The collector reads and writes no registry and no persistent state.
class ScanCollector {
public:
  static constexpr size_t CAPACITY = 16;

  struct Entry {
    SwitchBotReading reading;
    BleFormat format = BleFormat::WOIO;
  };

  void add(const SwitchBotReading& reading, BleFormat format) {
    if (!reading.valid) {
      return;
    }
    for (size_t i = 0; i < count_; ++i) {
      if (memcmp(entries_[i].reading.mac, reading.mac, 6) == 0) {
        if (reading.rssi > entries_[i].reading.rssi) {
          entries_[i].reading = reading;
          entries_[i].format = format;
        }
        return;
      }
    }
    if (count_ >= CAPACITY) {
      if (dropped_ < UINT16_MAX) {
        ++dropped_;
      }
      return;
    }
    entries_[count_].reading = reading;
    entries_[count_].format = format;
    ++count_;
  }

  size_t size() const {
    return count_;
  }

  const Entry& at(size_t index) const {
    static const Entry kEmpty{};
    return index < count_ ? entries_[index] : kEmpty;
  }

  uint16_t dropped() const {
    return dropped_;
  }

  // Slot number 1 to 3 of `mac` in `registry` (a stored reading or a fixed MAC), 0 for a free MAC.
  static uint8_t slotOf(const SwitchBotRegistry& registry, const uint8_t* mac) {
    for (size_t i = 0; i < MAX_SWITCHBOT_SENSORS; ++i) {
      if ((registry.slot(i).valid && memcmp(registry.slot(i).mac, mac, 6) == 0) ||
          (registry.isFixed(i) && memcmp(registry.fixedMac(i), mac, 6) == 0)) {
        return static_cast<uint8_t>(i + 1);
      }
    }
    return 0;
  }

  static const char* formatName(BleFormat format) {
    switch (format) {
      case BleFormat::WOIO: return "WOIO";
      case BleFormat::METER: return "METER";
      case BleFormat::BTHOME: return "BTHOME";
      case BleFormat::ATC: return "ATC";
      case BleFormat::THERMOPRO: return "THERMOPRO";
      default: return "WOIO";
    }
  }

private:
  Entry entries_[CAPACITY];
  size_t count_ = 0;
  uint16_t dropped_ = 0;
};

// Per slot low battery latch of the external sensors (config.ini key sensor_battery_limit_pct).
// Bits 0 to 4 are the registry slots. A bit sets when the reported battery is at or below the
// limit. It releases at the limit plus RELEASE_MARGIN_PCT or more; between the two it holds. A
// stale slot and a slot without a reported battery (-1) keep their bit: no new information
// arrived. An empty slot clears its bit. A limit of 0 switches the latch off and clears all bits.
// SwitchBot and BTHome packets both fill SwitchBotReading::battery_pct.
class SensorBatteryLatch {
public:
  static constexpr uint16_t ALL_MASK = static_cast<uint16_t>((1u << MAX_SWITCHBOT_SENSORS) - 1u);
  static constexpr uint8_t LIMIT_OFF = 0;
  static constexpr uint8_t MAX_LIMIT_PCT = 50;
  static constexpr uint8_t RELEASE_MARGIN_PCT = 5;

  // Latch bits (bit i is slot i + 1) as a tile mask (bit 0 onboard, bits 1 to 10 slots). The console command ALERTS
  // and the diagnostics alert lines share it.
  static uint16_t tileMask(uint16_t latch) { return static_cast<uint16_t>((latch & ALL_MASK) << 1); }

  static uint16_t update(uint16_t previous, const SwitchBotReading* slots, size_t slot_count, uint32_t now_ms,
                         uint8_t limit_pct, uint32_t stale_timeout_ms = SENSOR_STALE_TIMEOUT_MS) {
    if (limit_pct == LIMIT_OFF || limit_pct > MAX_LIMIT_PCT || slots == nullptr) {
      return 0;
    }
    uint16_t bits = 0;
    for (size_t i = 0; i < slot_count && i < MAX_SWITCHBOT_SENSORS; ++i) {
      const uint16_t mask = static_cast<uint16_t>(1u << i);
      const SwitchBotReading& r = slots[i];
      if (!r.valid) {
        continue;
      }
      uint16_t held = static_cast<uint16_t>(previous & mask);
      if (!r.isStale(now_ms, stale_timeout_ms) && r.battery_pct >= 0) {
        if (r.battery_pct <= static_cast<int>(limit_pct)) {
          held = mask;
        } else if (r.battery_pct >= static_cast<int>(limit_pct) + RELEASE_MARGIN_PCT) {
          held = 0;
        }
      }
      bits |= held;
    }
    return bits;
  }

  static bool isSet(uint16_t bits, size_t slot) {
    return slot < MAX_SWITCHBOT_SENSORS && (bits & (1u << slot)) != 0;
  }
};

} // namespace rlcd_panel
