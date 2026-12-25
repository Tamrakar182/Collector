#!/usr/bin/env bash
# Checks promises that a library update could quietly break: no Android permissions, and notices included.
set -euo pipefail
apk=$1
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
aapt2=$(find "$sdk/build-tools" -name aapt2 -type f | sort -V | tail -1)

permissions=$("$aapt2" dump permissions "$apk")
echo "$permissions"
if grep -q "uses-permission.*'android\.permission\." <<< "$permissions"; then
  echo "::error::The app asks for a system permission. Collector promises none; see androidApp/src/main/AndroidManifest.xml."
  exit 1
fi

files=$(unzip -Z1 "$apk")
for file in assets/mediapipe-notice.txt assets/composeResources/com.tamrakar.collector.resources/files/libraries.json; do
  grep -qxF "$file" <<< "$files" || { echo "::error::$file is missing from the app."; exit 1; }
done
echo "No system permissions, and licence notices are included."
