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

echo "== Flavor compile tasks =="
./gradlew :app:tasks --all | grep -E "compilePlayDebugKotlin|compileGithubDebugKotlin"
