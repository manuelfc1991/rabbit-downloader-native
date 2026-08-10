#!/usr/bin/env bash
# Installs the SDK packages this project needs to build against the latest Android
# release (API 36 / Android 16) and writes local.properties.
#
# Requires network access to dl.google.com.
set -euo pipefail

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
API="$(sed -n 's/^compileSdk = "\([0-9]*\)".*/\1/p' "$(dirname "$0")/../gradle/libs.versions.toml")"
API="${API:-36}"

if [ ! -x "$SDKMANAGER" ]; then
  echo "sdkmanager not found at $SDKMANAGER" >&2
  echo "Install the Android command-line tools first, or set ANDROID_SDK_ROOT." >&2
  exit 1
fi

echo "Using SDK root: $SDK_ROOT (target API $API)"

yes | "$SDKMANAGER" --licenses >/dev/null

"$SDKMANAGER" --install \
  "platforms;android-$API" \
  "build-tools;$API.0.0" \
  "platform-tools" \
  "cmdline-tools;latest"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
printf 'sdk.dir=%s\n' "$SDK_ROOT" > "$ROOT/local.properties"
echo "Wrote $ROOT/local.properties"

echo
echo "Installed packages:"
"$SDKMANAGER" --list_installed | grep -E "platforms;android-$API|build-tools;$API" || true

echo
echo "Next: ./gradlew :app:assembleGithubDebug"
