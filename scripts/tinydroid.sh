#!/usr/bin/env bash
# Build the debug app and run it in tinydroid, with its screen as a page in the browser.
#
# This is a quick look at the app without a phone, not a replacement for one: tinydroid is Android 11 only and runs nothing in the background.
# It refuses to start in virtual machines and containers, so it cannot run in CI.
#
#   scripts/tinydroid.sh                             # build, install, launch, ctrl-c to stop
#   scripts/tinydroid.sh --size 720x1280 --dpi 320   # extra options go to tinydroid
#
# If tinydroid already runs, the app is opened in there.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

readonly APK=app/build/outputs/apk/debug/app-debug.apk
readonly COMPONENT=xyz.stignarnia.shelfly.debugoss/xyz.stignarnia.shelfly.ui.main.MainActivity
build() {
  ./gradlew :app:assembleDebug
}

# Nothing below is specific to this app.
# Every project shares one tinydroid and its storage, so their apps are installed side by side: a computer runs only one tinydroid at a time anyway.
readonly HOME_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/tinydroid"
readonly LOG="$HOME_DIR/tinydroid.log"
readonly PORT=8931
readonly MAX_AGE_DAYS=7
# adb finds anything on port 5555 by itself under this name.
# Connecting to localhost:5555 as well would list the same device twice, and every adb command without -s would then fail.
export ANDROID_SERIAL=emulator-5554

# Download the latest release into the given folder, verify it and unpack it to unpacked/.
fetch() {
  local releases=https://github.com/zhinea/tinydroid/releases latest tag asset
  # The asset name carries the version, so the tag is read from where releases/latest redirects to.
  latest="$(curl -sSf -o /dev/null -w '%{redirect_url}' "$releases/latest")" || return 1
  tag="${latest##*/}"
  asset="tinydroid-$tag-linux-x86_64.tar.xz"
  curl -sSLf -o "$1/$asset" "$releases/download/$tag/$asset" || return 1
  curl -sSLf -o "$1/SHA256SUMS" "$releases/download/$tag/SHA256SUMS" || return 1
  (cd "$1" && grep -F "  $asset" SHA256SUMS | sha256sum -c --quiet -) || return 1
  mkdir "$1/unpacked" || return 1
  tar xJf "$1/$asset" -C "$1/unpacked" --strip-components=1 || return 1
  # Up to 0.11.5 the row of buttons is wider than a phone-shaped screen, which leaves the screen stuck to the left of an empty frame.
  # The page is compiled into the binary, so each replacement is padded to the length of what it replaces.
  # Later releases center the screen themselves, and there neither pattern matches.
  LC_ALL=C sed -i \
    -e 's/outline:0;background:#0b2a6f}/outline:0;margin:0 auto}     /' \
    -e 's/font:inherit;cursor:pointer}/font:11px arial;padding:0}  /' \
    "$1/unpacked/tinydroid"
}

# Fetch tinydroid when it is missing or older than a week, and keep the old copy when that fails.
# storage/ holds the installed apps and their data, so a refresh replaces everything except that.
ensure_tinydroid() {
  local program="$HOME_DIR/tinydroid" new="$HOME_DIR/new" entry name
  [ -x "$program" ] && [ -n "$(find "$program" -mtime "-$MAX_AGE_DAYS")" ] && return 0
  if [ "$(uname -s)-$(uname -m)" != Linux-x86_64 ]; then
    echo "error: tinydroid needs Linux x86_64, not $(uname -s) $(uname -m)" >&2
    return 1
  fi
  echo "fetching the latest tinydroid into $HOME_DIR..." >&2
  rm -rf "$new"
  mkdir -p "$new"
  if ! fetch "$new"; then
    rm -rf "$new"
    [ -x "$program" ] || { echo "error: could not download tinydroid." >&2; return 1; }
    echo "warning: could not refresh tinydroid, using the existing copy." >&2
    return 0
  fi
  for entry in "$new"/unpacked/*; do
    name="$(basename "$entry")"
    [ "$name" = storage ] && continue
    rm -rf "${HOME_DIR:?}/$name"
    mv "$entry" "$HOME_DIR/$name"
  done
  rm -rf "$new"
  # tar restores the release date, which would make every copy look stale.
  touch "$program"
}

device_ready() {
  [ "$(adb get-state 2>/dev/null)" = device ]
}

launch() {
  adb install -r "$APK"
  adb shell am start -n "$COMPONENT"
}

build
adb start-server

if device_ready; then
  if [ "$(adb shell getprop ro.product.model | tr -d '\r')" != Tinydroid ]; then
    echo "error: $ANDROID_SERIAL is another emulator, stop it first." >&2
    exit 1
  fi
  launch
  echo "opened in the tinydroid that already runs: http://localhost:$PORT" >&2
  exit 0
fi

ensure_tinydroid
"$HOME_DIR/tinydroid" --serve "$PORT" --net --adb 5555 --no-stats --size 1080x2400 --dpi 420 --gl gpu --budget 400 "$@" > "$LOG" 2>&1 &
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

launch
echo "running at http://localhost:$PORT - log in $LOG, ctrl-c to stop" >&2
if command -v xdg-open >/dev/null 2>&1; then
  xdg-open "http://localhost:$PORT" >/dev/null 2>&1 || true
fi
wait "$pid"
