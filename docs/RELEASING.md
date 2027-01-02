# Releasing

## Once: the signing key

Android only accepts updates signed with the same key. **If you lose it, people have to uninstall and lose their
collections**, so keep a backup and its passwords somewhere other than this computer.

```bash
keytool -genkeypair -v -keystore ~/collector-release.jks -alias collector -keyalg RSA -keysize 4096 -validity 10000
```

Give it to GitHub. The last three commands ask for the value, so it doesn't end up in your shell history:

```bash
base64 -i ~/collector-release.jks | gh secret set COLLECTOR_KEYSTORE_BASE64
gh secret set COLLECTOR_KEYSTORE_PASSWORD
gh secret set COLLECTOR_KEY_ALIAS      # collector
gh secret set COLLECTOR_KEY_PASSWORD   # the same as the keystore password, unless you chose another
```

To sign on your own computer, create `keystore.properties` in the project folder. Git ignores it.

```properties
storeFile=/absolute/path/to/collector-release.jks
storePassword=...
keyAlias=collector
keyPassword=...
```

Without it, release builds are signed with the debug key: fine for testing, never for publishing.

## Each release

1. Raise `versionCode` and `versionName` in `gradle.properties`, and `CURRENT_PROJECT_VERSION` and
   `MARKETING_VERSION` in the Xcode project.
2. Add a `## <version>` section to `CHANGELOG.md`.
3. Try cutouts in a release build on a real phone, and install it over the previous version.
4. If shared or iOS code changed, run Actions > iOS by hand; CI does not build it.
5. When CI is green on `main`, tag that commit `v<version>` and push the tag.
6. The Release workflow tests, builds, checks the signature and permissions, and publishes a GitHub release with an APK,
   an app bundle, the ProGuard mapping and checksums.
7. Right after that, run `scripts/publish-ios.sh` on a Mac with Xcode. It builds the unsigned `.ipa` and adds it to the release with
   `altstore.json`, the source for AltStore and SideStore. Until then that source's address leads nowhere, because it points to the latest
   release. `scripts/build-ios.sh` only builds them, in `build/ios/release`.

## The web app

Run `npm run deploy` in `backend` after raising the version, because the web app shows it. It publishes to the live site at once, from this
computer's files. People get the new version once they close Collector and open it again.

## Stores

- **Google Play:** upload the `.aab`. Google signs it again with its own key, so add the SHA-256 fingerprint under
  Test and release > App integrity to `backend/viewer/public/.well-known/assetlinks.json`, or links open the browser instead of the app. The privacy policy is `PRIVACY.md`; for Data safety, the app collects and shares
  nothing while `collector.server` is empty. With links on, answer again: people can upload encrypted copies.
- **Obtainium:** nothing to do. It reads the GitHub releases, so keep exactly one `.apk` in each.
- **OpenAPK:** submitted in January 2027 at https://www.openapk.net/submitapp/, not listed yet.
- **IzzyOnDroid:** not listed. Its policy has a limit of about 30 MB per APK, and Collector is about 68 MB. It also rejects apps with
  AI-generated code.
- **AltStore and SideStore:** people add the address of `altstore.json` themselves; see `INSTALL_IOS.md`. If the app gets a new permission text
  in `Info.plist`, the script adds it. Entitlements have to be added in `scripts/altstore.py`.
- **App Store:** not set up. It needs an Apple Developer team in Xcode, and automatic cutouts tested on an iPhone.
