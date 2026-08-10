#!/usr/bin/env bash
# Verifies every bundled native library/binary is 16 KB page-size compatible.
#
# Android 15+ devices may use 16 KB memory pages, and Google Play requires 16 KB
# alignment for apps targeting API 35+. Every PT_LOAD segment must have an
# alignment of at least 0x4000.
#
# Usage: scripts/check-16kb-alignment.sh [apk-or-directory ...]
# With no arguments it checks app/src/main/jniLibs plus any built APKs.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

fail=0
checked=0

check_so() {
  local so="$1" label="$2" bad
  bad="$(readelf -lW "$so" 2>/dev/null | awk '$1=="LOAD" { print $NF }' \
        | grep -v -E '^0x(4000|8000|10000)$' || true)"
  checked=$((checked + 1))
  if [ -n "$bad" ]; then
    echo "FAIL  $label  (LOAD alignment: $(echo "$bad" | tr '\n' ' '))"
    fail=1
  else
    echo "ok    $label"
  fi
}

scan_dir() {
  local dir="$1" prefix="$2" so
  while IFS= read -r so; do
    check_so "$so" "$prefix${so#"$dir"/}"
  done < <(find "$dir" -name '*.so' -type f)
}

scan_apk() {
  local apk="$1"
  local out="$TMP/$(basename "$apk").d"
  mkdir -p "$out"
  unzip -qo "$apk" 'lib/*' -d "$out" 2>/dev/null || true
  if [ -d "$out/lib" ]; then
    scan_dir "$out/lib" "$(basename "$apk"):"
  else
    echo "note  $(basename "$apk") contains no native libraries"
  fi
}

targets=()
[ $# -gt 0 ] && targets=("$@")
if [ ${#targets[@]} -eq 0 ]; then
  targets=("$ROOT/app/src/main/jniLibs")
  while IFS= read -r apk; do targets+=("$apk"); done \
    < <(find "$ROOT/app/build/outputs" -name '*.apk' -type f 2>/dev/null)
fi

for t in "${targets[@]}"; do
  if [ -d "$t" ]; then
    scan_dir "$t" ""
  elif [ -f "$t" ]; then
    case "$t" in
      *.apk|*.aab) scan_apk "$t" ;;
      *) check_so "$t" "$t" ;;
    esac
  else
    echo "skip  $t (not found)"
  fi
done

echo
if [ "$checked" -eq 0 ]; then
  echo "No native libraries examined."
  exit 0
fi
if [ "$fail" -ne 0 ]; then
  echo "$checked library/libraries checked - NOT 16 KB safe."
  exit 1
fi
echo "$checked library/libraries checked - all 16 KB page-size compatible."
