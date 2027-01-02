#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
fail() { echo "$1" >&2; exit 1; }
[[ $(uname -s) == Darwin ]] || fail "This needs a Mac with Xcode."
version=$(sed -n 's/^versionName=//p' gradle.properties)
code=$(sed -n 's/^versionCode=//p' gradle.properties)
server=$(sed -n 's/^collector.server=//p' gradle.properties)
out=build/ios/release
app=build/ios/derived/Build/Products/Release-iphoneos/Collector.app
ipa=$out/collector-v$version.ipa
rm -rf "$out" "$app"
mkdir -p "$out/Payload"

xcodebuild -quiet -project iosApp/iosApp.xcodeproj -scheme Collector -configuration Release \
  -destination 'generic/platform=iOS' -derivedDataPath build/ios/derived CODE_SIGNING_ALLOWED=NO build

info() { plutil -extract "$1" raw "$app/Info.plist"; }
[[ $(info CFBundleShortVersionString) == "$version" ]] || fail "The Xcode project's MARKETING_VERSION isn't $version."
[[ $(info CFBundleVersion) == "$code" ]] || fail "The Xcode project's CURRENT_PROJECT_VERSION isn't $code."
[[ $(info CollectorServer) == "$server" ]] || fail "The Xcode project's COLLECTOR_SERVER isn't $server."
resources=$app/compose-resources/composeResources/np.com.manjultamrakar.collector.resources
for file in "$app/PrivacyInfo.xcprivacy" "$resources/files/libraries.json"; do
  [[ -f $file ]] || fail "$file is missing."
done

ditto "$app" "$out/Payload/Collector.app"
(cd "$out" && zip -qryX "$(basename "$ipa")" Payload)
rm -r "$out/Payload"
unzip -tq "$ipa"
python3 scripts/altstore.py "$ipa" "$app/Info.plist" > "$out/altstore.json"
ls -l "$out"
