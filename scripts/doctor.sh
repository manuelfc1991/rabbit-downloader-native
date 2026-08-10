#!/usr/bin/env bash
set -euo pipefail

echo "== Toolchain =="
java -version

if [[ ! -f "./gradlew" ]]; then
  echo "gradlew missing"
  exit 1
fi
echo "gradle wrapper: OK"

echo "== Android env =="
echo "ANDROID_HOME=${ANDROID_HOME:-}"
echo "ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-}"

echo "== Android platform =="
REQUIRED_API="$(sed -n 's/^compileSdk = "\([0-9]*\)".*/\1/p' gradle/libs.versions.toml)"
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
echo "required compileSdk: ${REQUIRED_API:-unknown}"
if [[ -n "${REQUIRED_API:-}" && ! -d "$SDK_ROOT/platforms/android-$REQUIRED_API" ]]; then
  echo "MISSING: $SDK_ROOT/platforms/android-$REQUIRED_API"
  echo "Run: scripts/setup-android-sdk.sh"
  exit 1
fi
echo "platform android-$REQUIRED_API: OK"

echo "== 16 KB page-size check =="
bash scripts/check-16kb-alignment.sh

echo "== Flavor compile tasks =="
./gradlew :app:tasks --all | grep -E "compilePlayDebugKotlin|compileGithubDebugKotlin"
