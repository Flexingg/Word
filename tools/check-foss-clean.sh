#!/usr/bin/env bash
# Fails if a foss APK contains any Firebase or Google Play Services classes (it must be fully FOSS).
#   tools/check-foss-clean.sh app/build/outputs/apk/foss/debug/app-foss-debug.apk
set -euo pipefail
apk="${1:?usage: check-foss-clean.sh <foss.apk>}"
tool="${APKANALYZER:-$(ls "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"/cmdline-tools/*/bin/apkanalyzer | head -1)}"
classes="$("$tool" dex packages --defined-only "$apk" | awk '$1=="C"{print $NF}' | sort -u)"
total=$(printf '%s\n' "$classes" | grep -c . || true)
hits=$(printf '%s\n' "$classes" | grep -E '^com\.google\.(firebase|android\.gms|mlkit)\.' || true)
echo "classes defined in $apk: $total"
if [ -n "$hits" ]; then
  echo "FOUND $(printf '%s\n' "$hits" | wc -l) forbidden classes (com.google.firebase / android.gms / mlkit):"
  printf '%s\n' "$hits" | head -20
  exit 1
fi
echo "OK: no com.google.firebase, com.google.android.gms or com.google.mlkit classes"
