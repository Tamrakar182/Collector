<div align="center">

<img src="docs/images/icon.png" width="112" alt="">

# Collector

**An infinite canvas for photos and found things.**

Drop pictures in, cut stickers out of them, and arrange them however you like.<br>
Everything stays on your device.

[![CI](https://github.com/Tamrakar182/Collector/actions/workflows/ci.yml/badge.svg)](https://github.com/Tamrakar182/Collector/actions/workflows/ci.yml)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-FF5C35)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-5B4DF5)
![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-5B4DF5)

<img src="docs/images/library.webp" width="24%" alt="The library: four colourful collections with previews in different shapes">
<img src="docs/images/canvas.webp" width="24%" alt="A canvas with six cut-out stickers: a watch, a sleeping cat, a vase, a horse, a teapot and a clock">
<img src="docs/images/style.webp" width="24%" alt="Choosing a style for the cat sticker">
<img src="docs/images/dark.webp" width="24%" alt="Settings in dark mode">

</div>

## Download

### Android

Android 10 or later, on an arm64 device.

[![Download the APK](https://img.shields.io/badge/Download-APK-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Tamrakar182/Collector/releases/latest)
[![Get it on Obtainium](https://img.shields.io/badge/Obtainium-Get%20updates-5B4DF5?style=for-the-badge&logo=obtainium&logoColor=white)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Tamrakar182/Collector/)

- **APK:** download `collector-v<version>.apk` from the [latest release](https://github.com/Tamrakar182/Collector/releases/latest) and open it. Android asks you to allow
  installs from your browser the first time.
- **Obtainium:** installs Collector from GitHub and tells you about updates. Install
  [Obtainium](https://github.com/ImranR98/Obtainium) first, then tap the button on your phone.

### Web

[![Open the web app](https://img.shields.io/badge/Open-Web%20app-FF5C35?style=for-the-badge)](https://collector.manjultamrakar.com.np/app/)

Works in a recent Chrome, Edge, Firefox or Safari, and can be installed from the browser. There are no automatic cutouts
and no camera on the web.

### iOS

iOS or iPadOS 17 or later. Collector isn't in the App Store, so you sign and install it with your own Apple Account.

[![Download the IPA](https://img.shields.io/badge/Download-IPA-000000?style=for-the-badge&logo=apple&logoColor=white)](https://github.com/Tamrakar182/Collector/releases/latest)
[![How to install it](https://img.shields.io/badge/How%20to-Install-5B4DF5?style=for-the-badge)](docs/INSTALL_IOS.md)

- **AltStore or SideStore:** add this source, which also brings updates:
  ```
  https://github.com/Tamrakar182/Collector/releases/latest/download/altstore.json
  ```
- **Sideloadly:** download `collector-v<version>.ipa` from the [latest release](https://github.com/Tamrakar182/Collector/releases/latest) and install it from a computer.

With a free Apple Account the app has to be renewed every 7 days. The [guide](docs/INSTALL_IOS.md) has every step.

## Features

| Feature        | What it does                                                                                                                                                                            |
|----------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Canvas**     | Pan and zoom without edges. Move, scale, rotate, snap, layer, lock and hide.                                                                                                            |
| **Stickers**   | Finds the subject of a photo on the device; tap, paint or erase to adjust it. Ten looks, including polaroid, stamp, holographic and halftone, all editable later.                       |
| **Export**     | Save or share any photo or sticker, with or without a background, at the canvas size you choose.                                                                                        |
| **Library**    | Search, favourites, archive and trash, with real previews.                                                                                                                              |
| **History**    | Undo and redo survive closing the app.                                                                                                                                                  |
| **Appearance** | Seven themes, in light, dark and AMOLED.                                                                                                                                                |
| **Together**   | Invite people to a canvas and edit it at the same time, end-to-end encrypted. Changes made offline are merged when you're back.                                                         |
| **Sharing**    | Send a whole collection as a file that opens as an editable copy. Or send an encrypted link that opens in the app or any browser, ends when it's no longer used, and can be turned off. |
| **Private**    | No account. Nothing leaves the device unless you share it, and the network is used only for links. Diagnostics stay on the device, and you can view, export, clear or switch them off.  |

Built with Kotlin Multiplatform and Compose Multiplatform. Android comes first, iOS second. Version
0.7.0, in active
development; see [PROGRESS.md](PROGRESS.md) for what has been tested, what has not, and what is
next.

## Requirements

| For     | You need                                                                                         |
|---------|--------------------------------------------------------------------------------------------------|
| Build   | JDK 21 or later (Gradle fetches the JDK 25 it runs on), Android SDK platform 37.1; Xcode for iOS |
| Android | 10 (API 29) or later, arm64                                                                      |
| iOS     | 17 or later                                                                                      |

## Getting started

Point `local.properties` at your Android SDK, or open the project in Android Studio, which writes it
for you:

```properties
sdk.dir=/path/to/Android/sdk
```

The first Android build downloads about 43 MB of segmentation models and checks them by SHA-256.

**Android**, with an arm64 device or emulator connected:

```bash
./gradlew :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

**iOS:** open `iosApp/iosApp.xcodeproj` and run the `Collector` scheme, or build from the command
line:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme Collector \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro' build
```

Automatic cutouts do not run in the iOS simulator; the brushes do.

**Web:** needs Node 22.22 or later for the server. Then open http://localhost:8787 in a recent
Chrome, Edge, Firefox or Safari.

```bash
./gradlew :composeApp:wasmJsBrowserDistribution
cd backend && npm install && npm run dev
```

Collections stay in that browser. There are no automatic cutouts and no camera on the web.

**Tests**, no device needed:

```bash
./gradlew jvmTest
```

## Project layout

| Path                       | Contents                                            |
|----------------------------|-----------------------------------------------------|
| `core/model`               | Document, operations, reducer, undo                 |
| `core/canvas`              | Camera, geometry, spatial index, gestures, snapping |
| `core/imaging`             | Masks, cutting, sticker styles                      |
| `core/storage`             | SQLDelight databases and asset files                |
| `core/portable`            | `.collector` files                                  |
| `core/links`               | Encrypting, uploading and opening links             |
| `core/sync`                | Merging edits by several people                     |
| `core/analytics`           | On-device diagnostics                               |
| `segmentation/magic-touch` | Android subject segmentation, on MediaPipe          |
| `composeApp`               | Shared UI and rendering                             |
| `androidApp`, `iosApp`     | App entry points                                    |
| `backend`                  | Cloudflare Worker and web page for links            |

## Documentation

- [Architecture](docs/ARCHITECTURE.md): the operation log, rendering and gestures
- [Document format](docs/DOCUMENT_FORMAT.md): the `.collector` file
- [Links](backend/README.md): the server, the web page and what they can see
- [Live editing](docs/SYNC.md): how it works and what is left
- [Segmentation](docs/SEGMENTATION.md): how cutouts and stickers work
- [Analytics](docs/ANALYTICS.md): what is recorded, and how to read it
- [AGENTS.md](AGENTS.md): design rules for anyone changing the code, person or AI
- [Installing on iPhone and iPad](docs/INSTALL_IOS.md): sideloading, renewing and updating
- [Releasing](docs/RELEASING.md): signing, versions and the release workflow
- [Roadmap](docs/ROADMAP.md), [progress](PROGRESS.md) and [changelog](CHANGELOG.md)

## Contributing

Issues and pull requests are welcome; start with [CONTRIBUTING.md](CONTRIBUTING.md). Report security
problems
[privately](SECURITY.md).

## Licence

Collector is under the [MIT License](LICENSE). See also the [privacy policy](PRIVACY.md).

The libraries, font and models it uses keep their own licences, mostly Apache 2.0. The app lists all
of them in
Settings > Open-source licences, and the texts are in [`licenses/`](licenses).

The objects in the screenshots are from
the [Cleveland Museum of Art](https://www.clevelandart.org/open-access), which
shares these images under CC0.
