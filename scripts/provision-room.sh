#!/usr/bin/env bash
# Zero-touch HotelGTV provisioner for macOS & Linux (single room or batch CSV).
#
# Usage:
#   ./scripts/provision-room.sh --ip 192.168.1.50 --room 204 --server http://192.168.1.10:5080 --default-launcher
#   ./scripts/provision-room.sh --csv ./scripts/rooms.example.csv --server http://192.168.1.10:5080 --default-launcher
#   ./scripts/provision-room.sh --ip 192.168.1.50 --revert

set -euo pipefail

TV_IP=""
ROOM=""
SERVER_URL=""
CSV_FILE=""
APK_PATH=""
SET_DEFAULT=0
ADB_REVERSE=0
REVERT=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --ip) TV_IP="$2"; shift 2 ;;
    --room) ROOM="$2"; shift 2 ;;
    --server) SERVER_URL="$2"; shift 2 ;;
    --csv) CSV_FILE="$2"; shift 2 ;;
    --apk) APK_PATH="$2"; shift 2 ;;
    --default-launcher) SET_DEFAULT=1; shift ;;
    --adb-reverse) ADB_REVERSE=1; shift ;;
    --revert) REVERT=1; shift ;;
    *) echo "Unknown option: $1"; exit 1 ;;
  esac
done

command -v adb >/dev/null 2>&1 || { echo "Error: adb not found. Install android-platform-tools."; exit 1; }

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

resolve_apk() {
  if [[ -n "$APK_PATH" ]]; then echo "$APK_PATH"; return; fi
  if [[ -f "$REPO_ROOT/client/build/HotelGTV.apk" ]]; then
    echo "$REPO_ROOT/client/build/HotelGTV.apk"; return
  fi
  mkdir -p "$SCRIPT_DIR/.cache"
  local url
  url="$(curl -fsSL "https://api.github.com/repos/ssfdre38/hotelgtv-shell/releases/latest" | grep -oE 'https://[^"]+\.apk' | head -n 1)"
  [[ -n "$url" ]] || { echo "Failed to locate APK in latest GitHub release." >&2; exit 1; }
  local out="$SCRIPT_DIR/.cache/$(basename "$url")"
  [[ -f "$out" ]] || curl -fsSL "$url" -o "$out"
  echo "$out"
}

provision_one() {
  local ip="$1"
  local room="$2"
  local endpoint="$ip"
  [[ "$endpoint" == *:* ]] || endpoint="${ip}:5555"

  echo "=== Provisioning Room ${room:-N/A} ($endpoint) ==="
  adb connect "$endpoint" >/dev/null || true

  for i in $(seq 1 15); do
    if adb devices | grep -qE "^${endpoint}[[:space:]]+device$"; then break; fi
    if [[ $i -eq 1 ]]; then echo "  Accept 'Allow USB debugging' on TV screen ($endpoint)..."; fi
    sleep 2
  done

  if [[ $REVERT -eq 1 ]]; then
    adb -s "$endpoint" shell pm enable com.google.android.tungsten.setupwraith >/dev/null 2>&1 || true
    adb -s "$endpoint" shell pm enable com.google.android.apps.tv.launcherx >/dev/null 2>&1 || true
    adb -s "$endpoint" shell pm enable com.google.android.tvlauncher >/dev/null 2>&1 || true
    echo "  [OK] Reverted $endpoint to stock launcher."
    return
  fi

  adb -s "$endpoint" install -r "$APK_RESOLVED"
  if [[ $ADB_REVERSE -eq 1 ]]; then
    adb -s "$endpoint" reverse tcp:5080 tcp:5080
  fi

  local cmd=(adb -s "$endpoint" shell am start -n com.hotelgtv.shell/.MainActivity)
  [[ -n "$room" ]] && cmd+=(--es hotel_room "$room")
  [[ -n "$SERVER_URL" ]] && cmd+=(--es hotel_server "$SERVER_URL")
  "${cmd[@]}" >/dev/null

  if [[ $SET_DEFAULT -eq 1 ]]; then
    local pkgs
    pkgs="$(adb -s "$endpoint" shell pm list packages)"
    if echo "$pkgs" | grep -q "package:com.google.android.apps.tv.launcherx"; then
      adb -s "$endpoint" shell pm disable-user --user 0 com.google.android.apps.tv.launcherx >/dev/null
      adb -s "$endpoint" shell pm disable-user --user 0 com.google.android.tungsten.setupwraith >/dev/null 2>&1 || true
    elif echo "$pkgs" | grep -q "package:com.google.android.tvlauncher"; then
      adb -s "$endpoint" shell pm disable-user --user 0 com.google.android.tvlauncher >/dev/null
    fi
    adb -s "$endpoint" shell cmd package set-home-activity com.hotelgtv.shell/.MainActivity >/dev/null
  fi

  echo "  [OK] Room $room provisioned on $endpoint"
}

APK_RESOLVED=""
if [[ $REVERT -eq 0 ]]; then
  APK_RESOLVED="$(resolve_apk)"
  echo "[APK] Using $APK_RESOLVED"
fi

if [[ -n "$CSV_FILE" ]]; then
  tail -n +2 "$CSV_FILE" | while IFS=, read -r ip room; do
    ip="$(echo "$ip" | tr -d '\r ')"
    room="$(echo "$room" | tr -d '\r ')"
    [[ -n "$ip" ]] && provision_one "$ip" "$room"
  done
else
  [[ -n "$TV_IP" ]] || { echo "Specify --ip <TV_IP> or --csv <rooms.csv>"; exit 1; }
  provision_one "$TV_IP" "$ROOM"
fi
