#!/usr/bin/env bash
# Build the debug app and run it in tinydroid, with its screen as a page in the browser.
#
# This is a quick look at the app without a phone, not a replacement for one: tinydroid is Android 11 only and runs nothing in the background.
# It refuses to start in virtual machines and containers, so it cannot run in CI.
#
#   scripts/tinydroid.sh                       # build, install, launch, ctrl-c to stop
#   scripts/tinydroid.sh --size 720x1280 --dpi 320   # extra options go to tinydroid, last one wins
#
# The app and its data survive between runs in .tinydroid/storage.
# While it runs, adb sees it as emulator-5554, so scripts/logcat.sh and Gradle's device tasks work against it.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

# shellcheck source-path=SCRIPTDIR
# shellcheck source=lib/tools.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/tools.sh"

readonly PORT=8931
readonly PACKAGE=xyz.stignarnia.shelfly.debugoss
readonly LOG=.tinydroid/tinydroid.log
# adb finds anything on port 5555 by itself under this name.
# Connecting to localhost:5555 as well would list the same device twice, and every adb command without -s would then fail.
export ANDROID_SERIAL=emulator-5554

device_ready() {
  [ "$(adb get-state 2>/dev/null)" = device ]
}

adb start-server
if device_ready; then
  echo "error: $ANDROID_SERIAL is already running, stop it first." >&2
  exit 1
fi

ensure_tinydroid
./gradlew :app:assembleDebug

.tinydroid/tinydroid --serve "$PORT" --net --adb 5555 --no-stats --size 1080x2400 --dpi 420 "$@" > "$LOG" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT

for _ in $(seq 60); do
  device_ready && break
  if ! kill -0 "$pid" 2>/dev/null; then
    cat "$LOG" >&2
    exit 1
  fi
  sleep 0.5
done
if ! device_ready; then
  echo "error: adb did not find tinydroid within 30 seconds, see $LOG" >&2
  exit 1
fi

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n "$PACKAGE/xyz.stignarnia.shelfly.ui.main.MainActivity"

echo "Shelfly is at http://localhost:$PORT - log in $LOG, ctrl-c to stop" >&2
if command -v xdg-open >/dev/null 2>&1; then
  xdg-open "http://localhost:$PORT" >/dev/null 2>&1 || true
fi
wait "$pid"
