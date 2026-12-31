#!/usr/bin/env bash
# Tests of scripts/check-config.sh: the reason of each rejected line and the duplicate MAC check.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d -t rlcd_test_scripts.XXXXXX)"
trap 'rm -rf "${TMP}"' EXIT
CHECK="${REPO_ROOT}/scripts/check-config.sh"
fail=0

expect() { # <name> <condition result>
  if [[ "$2" == "0" ]]; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi
}

run_check() { # <file> -> sets out and status
  status=0
  out="$("${CHECK}" "$1" 2>&1)" || status=$?
}

# A valid config gives exit 0 and 0 rejected lines.
printf 'chime_volume_pct=40\nslot1_mac=AA:BB:CC:DD:EE:01\nslot3_mac=\n' > "${TMP}/valid.ini"
run_check "${TMP}/valid.ini"
expect "valid config exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "valid config 0 rejected" "$(grep -q '^REJECTED count=0$' <<<"${out}"; echo $?)"
expect "valid config no WARN line" "$(! grep -q '^WARN' <<<"${out}"; echo $?)"

# A duplicate MAC (slot 1 and slot 3, other case) prints the key and DUPLICATE_MAC.
printf 'slot1_mac=AA:BB:CC:DD:EE:01\nslot3_mac=aa:bb:cc:dd:ee:01\n' > "${TMP}/dup.ini"
run_check "${TMP}/dup.ini"
expect "duplicate MAC exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"
expect "duplicate MAC line" "$(grep -q '^REJECTED line=2 key=slot3_mac reason=DUPLICATE_MAC$' <<<"${out}"; echo $?)"

# Two empty MACs do not collide.
printf 'slot1_mac=\nslot3_mac=\n' > "${TMP}/empty.ini"
run_check "${TMP}/empty.ini"
expect "empty MACs exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "empty MACs 0 rejected" "$(grep -q '^REJECTED count=0$' <<<"${out}"; echo $?)"

# A bad value prints BAD_VALUE.
printf 'chime_volume_pct=abc\n' > "${TMP}/bad.ini"
run_check "${TMP}/bad.ini"
expect "bad value exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"
expect "bad value reason" "$(grep -q '^REJECTED line=1 key=chime_volume_pct reason=BAD_VALUE$' <<<"${out}"; echo $?)"

# A warning only: WARN line, REJECTED count=0 and exit 0 (the warning does not change the exit code).
printf 'wall_frsi_pct=70\n' > "${TMP}/warn.ini"
run_check "${TMP}/warn.ini"
expect "warning only exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "warning only WARN line" "$(grep -q '^WARN key=wall_frsi_pct reason=WALL_WITHOUT_OUTDOOR$' <<<"${out}"; echo $?)"
expect "warning only 0 rejected" "$(grep -q '^REJECTED count=0$' <<<"${out}"; echo $?)"

# NO_EFFECT: keys without effect on the USB-only firmware give one WARN line each and exit 0.
printf 'wake_interval_s=90\nnight_wake_interval_s=600\nbattery_offset_mv=-50\n' > "${TMP}/noeffect.ini"
run_check "${TMP}/noeffect.ini"
expect "no effect exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
for key in wake_interval_s night_wake_interval_s battery_offset_mv; do
  expect "no effect WARN ${key}" "$([[ $(grep -c "^WARN key=${key} reason=NO_EFFECT$" <<<"${out}") -eq 1 ]]; echo $?)"
done
printf 'wake_interval_s=60\nnight_wake_interval_s=0\nbattery_offset_mv=0\n' > "${TMP}/noeffect_default.ini"
run_check "${TMP}/noeffect_default.ini"
expect "no effect default no WARN" "$(! grep -q '^WARN' <<<"${out}"; echo $?)"

# The sample file stays valid.
run_check "${REPO_ROOT}/tools/sample_config.ini"
expect "sample config exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"

# The self-test of install-phone-apk.sh passes, and a broken target resolution fails it.
PHONE="${REPO_ROOT}/scripts/install-phone-apk.sh"
status=0
"${PHONE}" --self-test >/dev/null 2>&1 || status=$?
expect "install-phone-apk self-test exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
mkdir -p "${TMP}/broken/scripts"
sed 's/ADB=("${ADB_BIN}" -s "${TARGET}")/ADB=("${ADB_BIN}")/' "${PHONE}" > "${TMP}/broken/scripts/install-phone-apk.sh"
chmod +x "${TMP}/broken/scripts/install-phone-apk.sh"
status=0
"${TMP}/broken/scripts/install-phone-apk.sh" --self-test >/dev/null 2>&1 || status=$?
expect "broken install-phone-apk resolution exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"
status=0
"${PHONE}" --help >/dev/null 2>&1 || status=$?
expect "install-phone-apk help exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"

# The self-test of dump-logs.sh checks the file names and the VERIFY reply check against tests/fixtures/verify_reply_sample.txt.
DUMP="${REPO_ROOT}/scripts/dump-logs.sh"
status=0
out="$("${DUMP}" --self-test 2>&1)" || status=$?
expect "dump-logs self-test exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "dump-logs self-test checks the VERIFY sample" "$(grep -q 'VERIFY sample accepted' <<<"${out}"; echo $?)"
# A changed fixture (wrong CRC) fails the self-test: run a copy of the script against a copy of the repository layout.
mkdir -p "${TMP}/verify/scripts" "${TMP}/verify/tests/fixtures"
cp "${DUMP}" "${TMP}/verify/scripts/dump-logs.sh"
cp "${REPO_ROOT}/tests/fixtures/verify_reply_sample.txt" "${TMP}/verify/tests/fixtures/verify_reply_sample.txt"
sed -i.bak 's/^CRC32 .*/CRC32 00000000/' "${TMP}/verify/tests/fixtures/verify_reply_sample.txt"
status=0
"${TMP}/verify/scripts/dump-logs.sh" --self-test >/dev/null 2>&1 || status=$?
expect "dump-logs self-test fails for a wrong VERIFY CRC" "$([[ ${status} -eq 1 ]]; echo $?)"
grep -q -- '--verify' "${DUMP}"
expect "dump-logs usage lists --verify" "$?"

# The self-test of flash-firmware.sh checks the minimum free DRAM safeguard.
FLASH="${REPO_ROOT}/scripts/flash-firmware.sh"
status=0
out="$("${FLASH}" --self-test 2>&1)" || status=$?
expect "flash-firmware self-test exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "flash-firmware self-test passed output" "$(grep -q 'flash-firmware self-test passed.' <<<"${out}"; echo $?)"

# Exercise flash-firmware.sh --check-dram via argument and stdin pipe.
status=0
"${FLASH}" --check-dram "leaving 145784 bytes for local variables" >/dev/null 2>&1 || status=$?
expect "flash-firmware --check-dram arg pass exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
status=0
"${FLASH}" --check-dram "leaving 75904 bytes for local variables" >/dev/null 2>&1 || status=$?
expect "flash-firmware --check-dram arg fail exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"
status=0
printf 'leaving 145784 bytes for local variables\n' | "${FLASH}" --check-dram - >/dev/null 2>&1 || status=$?
expect "flash-firmware --check-dram stdin pass exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
status=0
printf 'leaving 75904 bytes for local variables\n' | "${FLASH}" --check-dram - >/dev/null 2>&1 || status=$?
expect "flash-firmware --check-dram stdin fail exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"

# Verify that no template in rlcd_panel declares local static non-const arrays.
# In templates, local static variables duplicate across every instantiation in BSS / DRAM.
status=0
bad_statics=$(python3 -c "
import glob, re

def check_file(path):
    content = open(path).read()
    content = re.sub(r'//.*', '', content)
    content = re.sub(r'/\*[\s\S]*?\*/', '', content)
    errors = []
    for tmpl in re.finditer(r'template\s*<[^>]+>', content):
        start = tmpl.end()
        brace_pos = content.find('{', start)
        if brace_pos == -1:
            continue
        depth = 1
        pos = brace_pos + 1
        while pos < len(content) and depth > 0:
            if content[pos] == '{':
                depth += 1
            elif content[pos] == '}':
                depth -= 1
            pos += 1
        body = content[brace_pos + 1 : pos - 1]
        for line in body.splitlines():
            line = line.strip()
            if 'static' not in line:
                continue
            if re.search(r'\bstatic\s+(?:const\b|constexpr\b)', line):
                continue
            m = re.search(r'\bstatic\s+[^;={}()]+?\s+([A-Za-z0-9_]+)\s*\[[^\]]*\]', line)
            if m:
                errors.append(f'{path}: {m.group(0)}')
    return errors

all_errors = []
for p in sorted(glob.glob('${REPO_ROOT}/rlcd_panel/*.h')):
    errs = check_file(p)
    if errs:
        all_errors.extend(errs)

if all_errors:
    print('\n'.join(all_errors))
    exit(1)
" 2>&1) || status=$?
if [[ ${status} -ne 0 ]]; then
  echo "${bad_statics}" >&2
fi
expect "no static arrays in template classes" "$([[ ${status} -eq 0 ]]; echo $?)"

# check-fixtures.sh: the self-test passes, the real reply samples match their CRC32 line, a changed byte fails.
FIXTURES_CHECK="${REPO_ROOT}/scripts/check-fixtures.sh"
status=0
out="$("${FIXTURES_CHECK}" --self-test 2>&1)" || status=$?
expect "check-fixtures self-test exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
status=0
out="$("${FIXTURES_CHECK}" 2>&1)" || status=$?
expect "check-fixtures real samples exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
expect "check-fixtures checks the OK-free samples" "$(grep -Eq 'checked 3[0-9] samples, 0 bad' <<<"${out}"; echo $?)"
mkdir -p "${TMP}/fx_empty"
status=0
"${FIXTURES_CHECK}" "${TMP}/fx_empty" >/dev/null 2>&1 || status=$?
expect "check-fixtures empty directory exit 2" "$([[ ${status} -eq 2 ]]; echo $?)"
mkdir -p "${TMP}/fx"
cp "${REPO_ROOT}"/tests/fixtures/*_reply*_sample.txt "${TMP}/fx/"
status=0
out="$("${FIXTURES_CHECK}" "${TMP}/fx" 2>&1)" || status=$?
expect "check-fixtures copy of the samples exit 0" "$([[ ${status} -eq 0 ]]; echo $?)"
# Change one byte of the body of a copy (first byte of the second line).
python3 -I - "${TMP}/fx/help_reply_sample.txt" <<'PY'
import sys
p = sys.argv[1]
d = bytearray(open(p, "rb").read())
i = d.index(b"\n") + 1
d[i] = d[i] ^ 0x01
open(p, "wb").write(d)
PY
status=0
out="$("${FIXTURES_CHECK}" "${TMP}/fx" 2>&1)" || status=$?
expect "check-fixtures changed byte exit 1" "$([[ ${status} -eq 1 ]]; echo $?)"
expect "check-fixtures names the changed file" "$(grep -qx 'BAD help_reply_sample.txt' <<<"${out}"; echo $?)"

exit "${fail}"
