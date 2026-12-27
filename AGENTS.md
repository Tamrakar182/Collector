# Collector: guide for coding agents

Offline-first infinite canvas for photos and found things. Kotlin Multiplatform + Compose Multiplatform;
Android first, iOS second, and a web app (Kotlin/Wasm). Read `PROGRESS.md` for what works and what is next.

## Commands

```bash
./gradlew jvmTest                       # all unit tests; fast, no device
./gradlew :androidApp:assembleDebug     # "Collector Debug", a separate app from the release one
./gradlew :androidApp:assembleRelease   # minified; debug key unless keystore.properties exists
./gradlew :composeApp:wasmJsBrowserDistribution   # the web app; `npm run dev` in backend then serves it at /app/
CHROME_BIN=... ./gradlew wasmJsBrowserTest          # the core tests in headless Chrome
xcodebuild -project iosApp/iosApp.xcodeproj -scheme Collector -destination 'platform=iOS Simulator,name=iPhone 17 Pro' build
```

Needs JDK 21 or later and Android platform 37.1. `local.properties` points at the SDK and is not checked in.

## Modules

- `core/model`: document, operations, reducer, undo. Pure Kotlin; no Compose, database or platform code.
- `core/analytics`: events, spans, recorder. Knows nothing about documents.
- `core/canvas`: camera, geometry, spatial index, gestures, snapping. Pure Kotlin.
- `core/imaging`: masks, cutting, sticker styles, and the `SubjectSegmenter` contract. Pure Kotlin.
- `segmentation/magic-touch`: the Android engine. Read `docs/SEGMENTATION.md` before touching it.
- `core/storage`: SQLDelight databases, asset files.
- `core/portable`: writes and reads `.collector` files, which are untrusted. See `docs/DOCUMENT_FORMAT.md` before changing any stored content.
- `core/sync`: merges edits by several people and keeps unsent ones apart. Pure Kotlin; `core/storage` saves it, the app has no shared canvases yet; see `docs/SYNC.md`.
- `core/links`: encrypts, uploads and opens shared links, and connects to rooms. `COLLECTOR_TEST_SERVER=http://localhost:8787` makes its tests use a running `npm run dev`. Its encryption must match `backend/viewer/src/seal.ts`.
- `core/web`: moves bytes between Kotlin and JavaScript. Web only.
- `backend`: the Cloudflare Worker and web page. Never deploy it without being asked. Run `npm test` there after a change.
- `composeApp`: all UI and rendering, plus `app/Platform.kt`, the only place for expect/actual.
- `composeApp/src/wasmJsMain`: the web app's entry point, page and pickers. Read "On the web" in `docs/ARCHITECTURE.md` before touching it.
- `androidApp`, `iosApp`: entry points. `androidApp/src/debug` holds adb test hooks.

## Rules that hold the design together

1. **Every document change is a `CanvasOperation`** made in `EditorState.apply` (or `DocumentStore` for library
   actions). Never write elements directly. An operation carries before and after, so it can be inverted.
2. **Operations are never edited or deleted** except with their whole document. Undo appends.
3. **Payload types are a storage format.** Add fields with defaults; never rename or reuse a `@SerialName`.
   Changing an element's content means bumping its `ElementType.version` and adding a migration.
4. **Every feature ships with analytics.** Use `analytics.track`, `span` or `error`. Values are numbers, booleans,
   enums or short tokens; there is deliberately no way to log free text, file names or photos. Nothing is uploaded.
5. **World coordinates are Double.** Convert to Float only after subtracting the camera.
6. **Nothing per frame may touch the database, decode an image or walk the whole document.** Read camera and gesture
   state only while drawing, so that moving things never recomposes.
7. **Storage has one lane** (`AppGraph.storage`). That ordering is what makes the log a log.
8. Only show tools that work. Without `collector.server`, Android has no permissions; with it, only `INTERNET`. Links are the only network use.
   Libraries can add permissions by themselves: check the merged manifest after adding one.
9. **Test release builds too.** Shrinking has broken a feature that worked in debug.

New element type: add its content and `ElementType` in `core/model`, add it to `BuiltInTypes`, and map an
`ElementRenderer` in `builtInRenderers`. Unknown types are kept and drawn as neutral boxes.

New database column: add a numbered `.sqm` migration beside `schemas/1.db`; the build verifies it.

## Checking your work

- Run `./gradlew jvmTest` after any change under `core/`. For one module: `./gradlew :core:model:jvmTest`.
  `composeApp` and `segmentation` have no unit tests, so build and try the app.
- Before finishing a change to cutouts, dependencies or ProGuard rules, try it in a release build.
- Debug builds have adb hooks for the open collection. `verify` rebuilds it from the log and compares; read the result
  with `adb logcat -s CollectorDebug`. The others are listed in `DebugActivity.kt`.

  ```bash
  adb shell am start -n np.com.manjultamrakar.collector.debug/np.com.manjultamrakar.collector.DebugActivity --es do verify
  ```

- The iOS simulator cannot run automatic cutouts. Say so rather than reporting them as tested.

## Keeping docs true

- `PROGRESS.md`: update when a feature lands. Keep "Verified" and "Not verified" honest; an emulator is not a phone.
- `docs/ANALYTICS.md`: add new events. `docs/ARCHITECTURE.md` and `docs/SEGMENTATION.md`: update when the design changes.
- `licenses/`: after changing a dependency, run `./gradlew updateLicences` and keep the result; CI checks it. For a new
  bundled font, model or asset, add its licence text here and an entry in `gradle/licences.gradle.kts`.
- `CHANGELOG.md`: add what users will notice. `PRIVACY.md` must stay true. Releases: `docs/RELEASING.md`.
