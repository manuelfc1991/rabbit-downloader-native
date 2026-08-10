#!/usr/bin/env bash
# Install and launch the debug APK on an emulator running on another PC.
#
# Android emulators bind adb to 127.0.0.1 on their own host, so you cannot
# `adb connect <ip>:5555` to them. Instead this forwards the remote machine's
# adb server (port 5037) over SSH and points the local adb client at it.
#
# Usage:
#   scripts/connect-remote-emulator.sh <user>@<host> [apk]
#   scripts/connect-remote-emulator.sh calnic@192.168.1.123
#
# On the remote PC, just have the emulator running and SSH key auth working.
# Nothing else to set up: its adb server binds to 127.0.0.1 and the tunnel
# reaches it there.
#
# Build the APK first, x86_64-only to keep the transfer small:
#   ./gradlew :app:assembleGithubDebug -Prabbit.abis=x86_64
set -euo pipefail

REMOTE="${1:-}"
if [ -z "$REMOTE" ]; then
  echo "usage: $0 <user>@<host> [apk]" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${2:-$ROOT/app/build/outputs/apk/github/debug/app-github-debug.apk}"
LOCAL_PORT="${ADB_TUNNEL_PORT:-15037}"

if [ ! -f "$APK" ]; then
  echo "APK not found: $APK" >&2
  echo "Build one first: ./gradlew :app:assembleGithubDebug -Prabbit.abis=x86_64" >&2
  exit 1
fi

# An x86_64 emulator needs x86_64 libs in the APK.
# Note: capture the listing first. Piping straight into `grep -q` makes grep exit
# early, unzip die on SIGPIPE, and `pipefail` report a false negative.
APK_ABIS="$(unzip -l "$APK" | sed -n 's|.*\(lib/[^/]*\)/.*|\1|p' | sort -u)"
if ! printf '%s\n' "$APK_ABIS" | grep -qx 'lib/x86_64'; then
  echo "WARNING: $APK has no lib/x86_64 entries." >&2
  echo "A standard x86_64 emulator will reject it (INSTALL_FAILED_NO_MATCHING_ABIS)." >&2
  echo "Rebuild with: ./gradlew :app:assembleGithubDebug -Prabbit.abis=x86_64" >&2
  exit 1
fi

if ! ssh -o BatchMode=yes -o ConnectTimeout=15 "$REMOTE" true 2>/dev/null; then
  echo "Cannot log in to $REMOTE with key auth." >&2
  echo "Check the username, then run: ssh-copy-id $REMOTE" >&2
  exit 1
fi

# A stale local adb server on the tunnel port would silently shadow the remote
# one: adb auto-starts a *local* daemon whenever ADB_SERVER_SOCKET is unreachable.
if (command -v ss >/dev/null && ss -ltn 2>/dev/null | grep -q ":$LOCAL_PORT\b"); then
  echo "Port $LOCAL_PORT is already in use. Free it or set ADB_TUNNEL_PORT." >&2
  exit 1
fi

echo "Starting the adb server on $REMOTE (if not already up)..."
ssh "$REMOTE" 'adb start-server || ~/Android/Sdk/platform-tools/adb start-server' >/dev/null 2>&1 || true

echo "Forwarding localhost:$LOCAL_PORT -> $REMOTE:5037 ..."
ssh -N -o BatchMode=yes -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
    -L "$LOCAL_PORT:localhost:5037" "$REMOTE" &
TUNNEL_PID=$!
cleanup() { kill "$TUNNEL_PID" 2>/dev/null || true; }
trap cleanup EXIT
sleep 3
kill -0 "$TUNNEL_PID" 2>/dev/null || { echo "SSH tunnel failed to start." >&2; exit 1; }

export ADB_SERVER_SOCKET="tcp:localhost:$LOCAL_PORT"

echo "Remote devices:"
adb devices -l
if ! adb devices | grep -qw device; then
  echo "No device on $REMOTE. Start the emulator there first." >&2
  exit 1
fi

echo
echo "Installing $(basename "$APK") ($(du -h "$APK" | cut -f1)) — this streams over the network..."
adb install -r "$APK"

adb shell am start -n com.rabbit.downloader/.MainActivity
echo
echo "Launched. Useful follow-ups (same shell):"
echo "  export ADB_SERVER_SOCKET=$ADB_SERVER_SOCKET"
echo "  adb logcat -s Aria2:* AndroidRuntime:E"
echo
echo "Note: the tunnel closes when this script exits. To keep a session open, run"
echo "  ssh -N -L $LOCAL_PORT:localhost:5037 $REMOTE"
echo "in one terminal and export ADB_SERVER_SOCKET in another."
