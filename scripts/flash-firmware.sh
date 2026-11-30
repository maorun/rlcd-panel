#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# Minimum free internal DRAM required after compile.
# The ESP32-S3 BLE controller (BLEDevice::init) requires ~65 KB of contiguous internal DRAM.
# Less free DRAM causes an immediate abort() on early boot.
MIN_FREE_DRAM_BYTES=115000

check_dram_usage() {
  local compile_output="$1"
  local min_free="${2:-${MIN_FREE_DRAM_BYTES}}"
  local free_bytes
  free_bytes=$(grep -oE 'leaving [0-9]+ bytes for local variables' <<<"${compile_output}" | grep -oE '[0-9]+' | tail -n 1 || true)
  if [[ -z "${free_bytes}" ]]; then
    echo "Warning: Could not determine free DRAM from compiler output." >&2
    return 0
  fi
  if (( 10#${free_bytes} < min_free )); then
    echo "Error: Firmware leaves only ${free_bytes} bytes of internal DRAM (minimum ${min_free} bytes required for BLE controller)." >&2
    return 1
  fi
  echo "DRAM check passed: ${free_bytes} bytes free (minimum ${min_free} bytes required)."
  return 0
}

run_self_test() {
  local sample_ok="Global variables use 181896 bytes (55%) of dynamic memory, leaving 145784 bytes for local variables. Maximum is 327680 bytes."
  local sample_boundary_ok="Global variables use 212680 bytes (64%) of dynamic memory, leaving 115000 bytes for local variables. Maximum is 327680 bytes."
  local sample_boundary_fail="Global variables use 212681 bytes (64%) of dynamic memory, leaving 114999 bytes for local variables. Maximum is 327680 bytes."
  local sample_fail="Global variables use 251776 bytes (76%) of dynamic memory, leaving 75904 bytes for local variables. Maximum is 327680 bytes."
  local sample_multi="Line 1: leaving 200000 bytes for local variables\nLine 2: leaving 75904 bytes for local variables."
  local sample_missing="Sketch uses 1634785 bytes of program storage space."

  check_dram_usage "${sample_ok}" >/dev/null 2>&1 || { echo "self-test failed: sample_ok rejected" >&2; return 1; }
  check_dram_usage "${sample_boundary_ok}" >/dev/null 2>&1 || { echo "self-test failed: sample_boundary_ok rejected" >&2; return 1; }
  if check_dram_usage "${sample_boundary_fail}" >/dev/null 2>&1; then
    echo "self-test failed: sample_boundary_fail accepted" >&2
    return 1
  fi
  if check_dram_usage "${sample_fail}" >/dev/null 2>&1; then
    echo "self-test failed: sample_fail accepted" >&2
    return 1
  fi
  if check_dram_usage "$(printf '%b' "${sample_multi}")" >/dev/null 2>&1; then
    echo "self-test failed: sample_multi accepted" >&2
    return 1
  fi
  check_dram_usage "${sample_missing}" >/dev/null 2>&1 || { echo "self-test failed: sample_missing rejected" >&2; return 1; }

  echo "flash-firmware self-test passed."
  return 0
}

if [[ "${1:-}" == "--self-test" ]]; then
  run_self_test
  exit 0
fi

if [[ "${1:-}" == "--check-dram" ]]; then
  input="${2:-}"
  if [[ -z "${input}" || "${input}" == "-" ]]; then
    input="$(cat)"
  fi
  check_dram_usage "${input}"
  exit 0
fi

PORT="${1:-}"
if [[ -z "${PORT}" ]]; then
  for candidate in /dev/cu.usbmodem* /dev/cu.usbserial* /dev/cu.wchusbserial*; do
    if [[ -e "${candidate}" ]]; then
      PORT="${candidate}"
      break
    fi
  done
fi

if [[ -z "${PORT}" ]]; then
  echo "Error: No ESP32-S3 USB serial port found. Connect the board or pass the port as argument 1." >&2
  exit 1
fi

# Read the build identity before the preview script changes tracked files. Untracked files do not count.
GIT_HASH="$(git -C "${REPO_ROOT}" rev-parse --short HEAD 2>/dev/null || echo unknown)"
if [[ "${GIT_HASH}" != "unknown" && -n "$(git -C "${REPO_ROOT}" status --porcelain --untracked-files=no 2>/dev/null)" ]]; then
  GIT_HASH="${GIT_HASH}-dirty"
fi

echo "=== 1. Generating Display Preview Image ==="
"${REPO_ROOT}/scripts/generate-display-preview.sh"

echo "=== 2. Compiling Firmware (git ${GIT_HASH}) ==="
COMPILE_LOG="$(mktemp -t rlcd_compile.XXXXXX)"
trap 'rm -f "${COMPILE_LOG}"' EXIT
# arduino-cli removes one quote level itself, so the hash needs a plain double quote pair.
arduino-cli compile --build-property "compiler.cpp.extra_flags=-DRLCD_GIT_HASH=\"${GIT_HASH}\"" "${REPO_ROOT}/rlcd_panel" 2>&1 | tee "${COMPILE_LOG}"
check_dram_usage "$(cat "${COMPILE_LOG}")"

echo "=== 3. Uploading Firmware to ${PORT} ==="
arduino-cli upload -p "${PORT}" "${REPO_ROOT}/rlcd_panel"

echo "Flash complete."
