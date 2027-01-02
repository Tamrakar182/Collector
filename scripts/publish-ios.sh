#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=Tamrakar182/Collector
tag=v$(sed -n 's/^versionName=//p' gradle.properties)
sources=(composeApp core iosApp gradle build.gradle.kts settings.gradle.kts gradle.properties CHANGELOG.md)
fail() { echo "$1" >&2; exit 1; }

git fetch -q origin tag "$tag" || fail "Can't find $tag on GitHub. Push the tag first."
[[ -z $(git status --porcelain -- "${sources[@]}") ]] || fail "The app has uncommitted changes, which $tag doesn't have."
git diff --quiet "$tag" HEAD -- "${sources[@]}" || fail "The app has changed since $tag. Run: git switch --detach $tag"
files=$(gh release view "$tag" --repo "$repo" --json assets --jq '.assets[].name') || fail "There is no release $tag yet. Wait for the Release workflow."
! grep -q '\.ipa$' <<< "$files" || fail "Release $tag already has an .ipa."

scripts/build-ios.sh
gh release upload "$tag" build/ios/release/*.ipa --repo "$repo"
gh release upload "$tag" build/ios/release/altstore.json --repo "$repo"
echo "Done: https://github.com/$repo/releases/tag/$tag"
