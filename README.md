# Collector

[![CI](https://github.com/Tamrakar182/Collector/actions/workflows/ci.yml/badge.svg)](https://github.com/Tamrakar182/Collector/actions/workflows/ci.yml)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-blue.svg)](LICENSE)

An infinite canvas for photos and found things. Drop pictures in, cut stickers out of them, and arrange them however you
like. Everything stays on your device.

Built with Kotlin Multiplatform and Compose Multiplatform. Android comes first, iOS second. Version 0.2.0, in active
development; see [PROGRESS.md](PROGRESS.md) for what has been tested, what has not, and what is next.

## Features

- **Canvas:** pan and zoom without edges; move, scale, rotate, snap, layer, lock and hide.
- **Stickers:** finds the subject of a photo on the device, then lets you tap, paint or erase to adjust the cutout.
  Ten looks, including polaroid, stamp, holographic and halftone, all editable later.
- **Library:** search, favourites, archive and trash, with real previews.
- **History:** undo and redo survive closing the app.
- **Appearance:** seven themes, with light, dark and AMOLED modes.
- **Private:** no account and no uploads. The Android app has no network permission. Diagnostics stay on the device and
  can be viewed, exported, cleared or switched off.

## Requirements

| | |
|---|---|
| Build | JDK 21 or later (Gradle fetches the JDK 25 it runs on), Android SDK platform 37.1; Xcode for iOS |
| Android | 10 (API 29) or later, arm64 |
| iOS | 17 or later |

## Getting started

Point `local.properties` at your Android SDK, or open the project in Android Studio, which writes it for you:

```properties
sdk.dir=/path/to/Android/sdk
```

The first Android build downloads about 43 MB of segmentation models and checks them by SHA-256.

**Android**, with an arm64 device or emulator connected:

```bash
./gradlew :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

**iOS:** open `iosApp/iosApp.xcodeproj` and run the `Collector` scheme, or build from the command line:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme Collector \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro' build
```

Automatic cutouts do not run in the iOS simulator; the brushes do.

**Tests**, no device needed:

```bash
./gradlew jvmTest
```

## Project layout

| Path | Contents |
|---|---|
| `core/model` | Document, operations, reducer, undo |
| `core/canvas` | Camera, geometry, spatial index, gestures, snapping |
| `core/imaging` | Masks, cutting, sticker styles |
| `core/storage` | SQLDelight databases and asset files |
| `core/analytics` | On-device diagnostics |
| `segmentation/magic-touch` | Android subject segmentation, on MediaPipe |
| `composeApp` | Shared UI and rendering |
| `androidApp`, `iosApp` | App entry points |

## Documentation

- [Architecture](docs/ARCHITECTURE.md): the operation log, rendering and gestures
- [Segmentation](docs/SEGMENTATION.md): how cutouts and stickers work
- [Analytics](docs/ANALYTICS.md): what is recorded, and how to read it
- [AGENTS.md](AGENTS.md): design rules for anyone changing the code, person or AI
- [Releasing](docs/RELEASING.md): signing, versions and the release workflow
- [Changelog](CHANGELOG.md) and [progress](PROGRESS.md)

## Contributing

Issues and pull requests are welcome; start with [CONTRIBUTING.md](CONTRIBUTING.md). Report security problems
[privately](SECURITY.md).

## Licence

Collector is under the [MIT License](LICENSE). See also the [privacy policy](PRIVACY.md).

The libraries, font and models it uses keep their own licences, mostly Apache 2.0. The app lists all of them in
Settings > Open-source licences, and the texts are in [`licenses/`](licenses).
