#!/usr/bin/env bash
# Prints the one APK under a build folder. A release has a single APK: the app's update check and Obtainium rely on it.
set -euo pipefail
folder="${1:?Usage: scripts/single-apk.sh <folder>}"
apks="$(find "$folder" -type f -name '*.apk')"
count="$(grep -c . <<<"$apks" || true)"
if [[ "$count" != 1 ]]; then
  echo "::error::Expected one APK in $folder, found $count." >&2
  [[ -z "$apks" ]] || echo "$apks" >&2
  exit 1
fi
echo "$apks"
