#!/usr/bin/env bash
set -euo pipefail
apk=$1
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
aapt2=$(find "$sdk/build-tools" -name aapt2 -type f | sort -V | tail -1)

allowed='^$'
grep -qE '^collector\.server=.+' "$(dirname "$0")/../../gradle.properties" && allowed="name='android\.permission\.INTERNET'"

permissions=$("$aapt2" dump permissions "$apk")
echo "$permissions"
if grep "uses-permission.*'android\.permission\." <<< "$permissions" | grep -qv "$allowed"; then
  echo "::error::The app asks for a system permission it shouldn't. See androidApp/src/main/AndroidManifest.xml."
  exit 1
fi

manifest=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
if grep -q "com\.google\.android\.datatransport" <<< "$manifest"; then
  echo "::error::MediaPipe's statistics uploader is back in the manifest. Remove it in androidApp/src/main/AndroidManifest.xml."
  exit 1
fi

files=$(unzip -Z1 "$apk")
for file in assets/mediapipe-notice.txt assets/composeResources/np.com.manjultamrakar.collector.resources/files/libraries.json; do
  grep -qxF "$file" <<< "$files" || { echo "::error::$file is missing from the app."; exit 1; }
done
echo "No unexpected system permissions, no statistics uploader, and licence notices are included."
