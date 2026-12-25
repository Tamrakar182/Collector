# Releasing

## Once: the signing key

Android only accepts updates signed with the same key. **If you lose it, people have to uninstall and lose their
collections**, so keep a backup and its passwords somewhere other than this computer.

```bash
keytool -genkeypair -v -keystore release.jks -alias collector -keyalg RSA -keysize 4096 -validity 10000
```

To sign on your own computer, put `keystore.properties` in the project folder. Git ignores it and `*.jks`:

```properties
storeFile=release.jks
storePassword=...
keyAlias=collector
keyPassword=...
```

Without it, release builds are signed with the debug key: fine for testing, never for publishing.

For GitHub, make an environment called `release` (Settings > Environments), limit it to tags matching `v*`, and add:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | output of `base64 -i release.jks` |
| `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` | as above |

## Each release

1. Raise `versionCode` and `versionName` in `androidApp/build.gradle.kts`, and `CURRENT_PROJECT_VERSION` and
   `MARKETING_VERSION` in the Xcode project.
2. Add a `## <version>` section to `CHANGELOG.md`.
3. Try cutouts in a release build on a real phone, and install it over the previous version.
4. When CI is green on `main`, tag that commit `v<version>` and push the tag.
5. The Release workflow tests, builds, checks the signature and permissions, and drafts a GitHub release with an APK, an
   app bundle, the ProGuard mapping and checksums. Look it over and publish it.

## Stores

- **Google Play:** upload the `.aab`. The privacy policy is `PRIVACY.md`; for Data safety, the app collects and shares
  nothing.
- **App Store:** not set up. It needs an Apple Developer team in Xcode, and automatic cutouts tested on an iPhone.
