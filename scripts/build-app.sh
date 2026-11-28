#!/usr/bin/env bash
# Builds and signs the standalone macOS companion bundle "RLCD Companion.app" into ~/Applications (or --dest <dir>).
# Pass --rebuild to quit a running instance, replace the bundle, and reopen the app.
# The WidgetKit extension (Sources/RlcdWidget) goes into Contents/PlugIns/RlcdWidget.appex and is signed first.
# Signing is ad-hoc by default. The app group needs a real identity: set RLCD_CODESIGN_IDENTITY (for example
# "Apple Development: Name (TEAMID)") to sign with the app group entitlements; ad-hoc builds skip them, so the
# widget then shows "--". A restricted entitlement such as the app group also needs a provisioning profile on
# macOS: set RLCD_APP_PROFILE and RLCD_WIDGET_PROFILE (paths to the .provisionprofile files of the app and of
# the extension); the script embeds them before it signs. The app group id is `group.com.maorun.rlcd-companion`
# (WidgetSnapshot.appGroup, both entitlements files); a team-prefixed id needs all three places changed.
set -euo pipefail

REBUILD=0
DEST_DIR="${RLCD_APP_DIR:-${HOME}/Applications}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --rebuild)
      REBUILD=1
      shift
      ;;
    --dest)
      if [[ $# -lt 2 || -z "${2:-}" ]]; then
        echo "usage: $0 [--rebuild] [--dest <dir>]" >&2
        exit 2
      fi
      DEST_DIR="$2"
      shift 2
      ;;
    *)
      echo "usage: $0 [--rebuild] [--dest <dir>]" >&2
      exit 2
      ;;
  esac
done

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PKG_DIR="${REPO_ROOT}/macos/RlcdCompanion"
PLIST_SRC="${PKG_DIR}/Info.plist"
WIDGET_PLIST_SRC="${PKG_DIR}/RlcdWidget-Info.plist"
WIDGET_EXEC="RlcdWidget"
WIDGET_BUNDLE="${WIDGET_EXEC}.appex"
SIGN_IDENTITY="${RLCD_CODESIGN_IDENTITY:--}"
APP_PROFILE="${RLCD_APP_PROFILE:-}"
WIDGET_PROFILE="${RLCD_WIDGET_PROFILE:-}"
APP_NAME="RLCD Companion.app"
APP_EXEC="RlcdCompanion"
FINAL_APP="${DEST_DIR}/${APP_NAME}"

if pgrep -x "${APP_EXEC}" >/dev/null 2>&1; then
  if [[ "${REBUILD}" -eq 0 ]]; then
    echo "ERROR ${APP_NAME} is running. Quit the app first or pass --rebuild." >&2
    exit 1
  fi
  osascript -e 'tell application "RLCD Companion" to quit' >/dev/null 2>&1 || true
  for _ in {1..30}; do
    if ! pgrep -x "${APP_EXEC}" >/dev/null 2>&1; then
      break
    fi
    sleep 0.1
  done
  if pgrep -x "${APP_EXEC}" >/dev/null 2>&1; then
    pkill -x "${APP_EXEC}" >/dev/null 2>&1 || true
    for _ in {1..20}; do
      if ! pgrep -x "${APP_EXEC}" >/dev/null 2>&1; then
        break
      fi
      sleep 0.1
    done
  fi
fi

(
  cd "${PKG_DIR}"
  swift build -c release --disable-sandbox
)

BIN_DIR="$(cd "${PKG_DIR}" && swift build -c release --disable-sandbox --show-bin-path)"
BIN_PATH="${BIN_DIR}/${APP_EXEC}"
WIDGET_BIN_PATH="${BIN_DIR}/${WIDGET_EXEC}"
for bin in "${BIN_PATH}" "${WIDGET_BIN_PATH}"; do
  if [[ ! -x "${bin}" ]]; then
    echo "ERROR release binary not found at ${bin}" >&2
    exit 1
  fi
done

STAGE_DIR="$(mktemp -d -t rlcd_companion_app.XXXXXX)"
trap 'rm -rf "${STAGE_DIR}"' EXIT
STAGE_APP="${STAGE_DIR}/${APP_NAME}"

mkdir -p "${STAGE_APP}/Contents/MacOS" "${STAGE_APP}/Contents/Resources"
cp "${BIN_PATH}" "${STAGE_APP}/Contents/MacOS/${APP_EXEC}"
chmod 0755 "${STAGE_APP}/Contents/MacOS/${APP_EXEC}"
cp "${PLIST_SRC}" "${STAGE_APP}/Contents/Info.plist"
chmod 0644 "${STAGE_APP}/Contents/Info.plist"
printf 'APPL????' > "${STAGE_APP}/Contents/PkgInfo"

STAGE_WIDGET="${STAGE_APP}/Contents/PlugIns/${WIDGET_BUNDLE}"
mkdir -p "${STAGE_WIDGET}/Contents/MacOS"
cp "${WIDGET_BIN_PATH}" "${STAGE_WIDGET}/Contents/MacOS/${WIDGET_EXEC}"
chmod 0755 "${STAGE_WIDGET}/Contents/MacOS/${WIDGET_EXEC}"
cp "${WIDGET_PLIST_SRC}" "${STAGE_WIDGET}/Contents/Info.plist"
chmod 0644 "${STAGE_WIDGET}/Contents/Info.plist"

plutil -lint "${STAGE_APP}/Contents/Info.plist" >/dev/null
plutil -lint "${STAGE_WIDGET}/Contents/Info.plist" >/dev/null

for profile in "${APP_PROFILE}" "${WIDGET_PROFILE}"; do
  if [[ -n "${profile}" && ! -f "${profile}" ]]; then
    echo "ERROR provisioning profile not found: ${profile}" >&2
    exit 1
  fi
done
if [[ -n "${APP_PROFILE}" ]]; then
  cp "${APP_PROFILE}" "${STAGE_APP}/Contents/embedded.provisionprofile"
fi
if [[ -n "${WIDGET_PROFILE}" ]]; then
  cp "${WIDGET_PROFILE}" "${STAGE_WIDGET}/Contents/embedded.provisionprofile"
fi

# Sign inside out: the extension first with its own entitlements, then the app. No --deep on the signing
# call, because --deep would give the extension the entitlements of the app.
if [[ "${SIGN_IDENTITY}" == "-" ]]; then
  WIDGET_ENTITLEMENTS="${PKG_DIR}/RlcdWidget.adhoc.entitlements"
  codesign --force --sign - --entitlements "${WIDGET_ENTITLEMENTS}" "${STAGE_WIDGET}"
  codesign --force --sign - "${STAGE_APP}"
else
  codesign --force --options runtime --sign "${SIGN_IDENTITY}" \
    --entitlements "${PKG_DIR}/RlcdWidget.entitlements" "${STAGE_WIDGET}"
  codesign --force --options runtime --sign "${SIGN_IDENTITY}" \
    --entitlements "${PKG_DIR}/RlcdCompanion.entitlements" "${STAGE_APP}"
fi
codesign --verify --deep --strict "${STAGE_APP}"

mkdir -p "${DEST_DIR}"
rm -rf "${FINAL_APP}"
mv "${STAGE_APP}" "${FINAL_APP}"

echo "Built and signed: ${FINAL_APP}"

if [[ "${REBUILD}" -eq 1 ]]; then
  open "${FINAL_APP}"
fi
