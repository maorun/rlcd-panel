#!/usr/bin/env bash
# Checks the CRC32 line of each console reply sample in tests/fixtures/.
# The CRC-32 (IEEE, same value as SerialCrc32) covers all bytes before the CRC32 line, the BEGIN line included.
# A sample without a CRC32 line is skipped only when it is no BEGIN reply (an OK or ERR reply).
# Usage: check-fixtures.sh [--self-test] [directory]
# Exit codes: 0 all samples match, 1 a mismatch (BAD <file>), 2 usage error or no sample found.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

check_dir() { # <directory> -> prints BAD <file> per mismatch; exit 1 on mismatch, 2 without a sample
  python3 -I - "$1" <<'PY'
import glob, os, re, sys, zlib

directory = sys.argv[1]
files = sorted(glob.glob(os.path.join(directory, "*_reply*_sample.txt")))
if not files:
    print(f"no reply sample in {directory}", file=sys.stderr)
    sys.exit(2)
bad = 0
checked = 0
for path in files:
    data = open(path, "rb").read()
    matches = list(re.finditer(rb"(?:^|\n)CRC32 ([0-9a-f]{8})\n$", data))
    if not matches:
        # A BEGIN reply or a line that starts with CRC32 needs a valid last CRC32 line.
        if data.startswith(b"BEGIN") or re.search(rb"(?:^|\n)CRC32", data):
            print(f"BAD {os.path.basename(path)}")
            bad += 1
        continue
    m = matches[-1]
    body = data[: m.start() + (1 if data[m.start():m.start() + 1] == b"\n" else 0)]
    checked += 1
    if f"{zlib.crc32(body) & 0xFFFFFFFF:08x}" != m.group(1).decode():
        print(f"BAD {os.path.basename(path)}")
        bad += 1
print(f"checked {checked} samples, {bad} bad", file=sys.stderr)
sys.exit(1 if bad else 0)
PY
}

self_test() {
  local tmp status
  tmp="$(mktemp -d -t rlcd_fixtures.XXXXXX)"
  trap "rm -rf '${tmp}'" EXIT
  # CRC-32 of "BEGIN X\nrow\n" is computed here, not copied from a sample.
  local crc
  crc="$(printf 'BEGIN X\nrow\n' | python3 -I -c 'import sys, zlib; print(f"{zlib.crc32(sys.stdin.buffer.read()) & 0xFFFFFFFF:08x}")')"
  printf 'BEGIN X\nrow\nCRC32 %s\n' "${crc}" > "${tmp}/good_reply_sample.txt"
  printf 'OK SET key\n' > "${tmp}/ok_reply_sample.txt"
  status=0
  check_dir "${tmp}" >/dev/null 2>&1 || status=$?
  [[ ${status} -eq 0 ]] || { echo "self-test FAIL: good sample rejected (exit ${status})"; return 1; }
  printf 'BEGIN X\nrox\nCRC32 %s\n' "${crc}" > "${tmp}/bad_reply_sample.txt"
  status=0
  local out
  out="$(check_dir "${tmp}" 2>/dev/null)" || status=$?
  [[ ${status} -eq 1 && "${out}" == "BAD bad_reply_sample.txt" ]] || { echo "self-test FAIL: bad sample not reported (exit ${status})"; return 1; }
  # A BEGIN reply without a CRC32 line is bad.
  rm -f "${tmp}/bad_reply_sample.txt"
  printf 'BEGIN X\nrow\n' > "${tmp}/nocrc_reply_sample.txt"
  status=0
  out="$(check_dir "${tmp}" 2>/dev/null)" || status=$?
  [[ ${status} -eq 1 && "${out}" == "BAD nocrc_reply_sample.txt" ]] || { echo "self-test FAIL: missing CRC32 line not reported (exit ${status})"; return 1; }
  # CRC32 as plain text inside a row is no CRC32 line, an uppercase CRC is bad.
  rm -f "${tmp}/nocrc_reply_sample.txt"
  printf 'x,CRC32 row\n' > "${tmp}/text_reply_sample.txt"
  status=0
  check_dir "${tmp}" >/dev/null 2>&1 || status=$?
  [[ ${status} -eq 0 ]] || { echo "self-test FAIL: stray CRC32 text rejected (exit ${status})"; return 1; }
  rm -f "${tmp}/text_reply_sample.txt"
  printf 'BEGIN X\nrow\nCRC32 %s\n' "${crc^^}" > "${tmp}/upper_reply_sample.txt"
  status=0
  out="$(check_dir "${tmp}" 2>/dev/null)" || status=$?
  [[ ${status} -eq 1 && "${out}" == "BAD upper_reply_sample.txt" ]] || { echo "self-test FAIL: uppercase CRC not reported (exit ${status})"; return 1; }
  echo "check-fixtures self-test passed."
}

if [[ $# -gt 1 ]]; then echo "too many arguments" >&2; exit 2; fi
case "${1:-}" in
  --self-test) self_test ;;
  -h|--help) sed -n '2,7p' "${BASH_SOURCE[0]}" ;;
  "") check_dir "${REPO_ROOT}/tests/fixtures" ;;
  -*) echo "unknown option $1" >&2; exit 2 ;;
  *) [[ -d "$1" ]] || { echo "not a directory: $1" >&2; exit 2; }; check_dir "$1" ;;
esac
