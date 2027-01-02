# Progress

Last updated 2026-12-30. Phases follow the product brief and are listed in
[docs/ROADMAP.md](docs/ROADMAP.md); this file separates what was tested from what was not.

## Done: Phase 0 and Phase 1 (Android)

Library (create, rename, search, favourite, archive, trash, duplicate, grid and list, real previews), infinite canvas,
photo import, select and multi-select, move, scale, rotate, snapping, layers, lock, hide, opacity, duplicate, delete,
undo and redo that survive restarts, paper, pattern, seven themes, light, dark and AMOLED, settings, performance overlay,
on-device diagnostics.

### Verified
- Unit tests: reducer, undo, random-session replay, storage, checkpoints, assets, camera, index, snapping, gestures, analytics.
- Android 17 emulator: the full flow by hand-driven input, including two-finger gestures, force-kill and reopen with
  content, viewport and redo intact, landscape, 1.6x text, and the minified release build.
- Android 10 emulator: launch, import, force-kill and reopen.
- iPhone 17 Pro simulator: builds, launches, and shows the library.

### Measured (emulator on a Mac, 60 Hz; not a phone)
- 10,000 pieces all visible, panning, release build: median frame 17 ms, 95th percentile 19 ms.
- 1,000 distinct photos, 905 to 1,000 visible, panning, debug build on Android 10: median frame interval 17 ms, 95th
  percentile 23 to 36 ms.
- Importing those 1,000 generated photos took 69 s. Release cold start 350 to 741 ms.

### Not verified
- Any physical phone, 120 Hz, haptics, TalkBack.
- Choosing several photos in the system picker: single picks were tested; bulk import used the debug hook, which joins
  the same code just after the picker.

## Known gaps in Phase 1
- No viewport bookmarks, minimap, align or distribute, or custom seed colours.
- Trash is emptied by hand only. History cannot be compacted yet, so deleted photos keep using space.
- Unsaved work is limited to an edit still being written when the process dies.

## Done: Phase 2

Cutting stickers out of photos: automatic subject finding, tap to add or remove, paint and erase, several separate
stickers from one photo, re-editing later. Ten looks (original, outline, shadow, polaroid, stamp, holographic, pattern,
halftone, mono, pixel) with colour, width and shadow. Camera capture, receiving shared photos on Android, photo import on
iOS, and stickers that are touched by their shape. See `docs/SEGMENTATION.md`.

### Verified
- 76 unit tests in all, adding masks, brushes, cutting, styles, replace and content operations, and asset retention.
- Android 17 emulator: cut, tap to add, split in two, paint, erase, re-edit, restyle, undo, camera capture, sharing from
  Google Photos, refusing a share of the app's own files, force-kill. Cutting also in the minified release build.
- Android 10 emulator: import, cut, place, force-kill and reopen, debug and release, including a 12 MP photo. Its 48 MB
  memory limit exposed an out-of-memory failure in edge refinement, now fixed.
- iPhone 17 Pro simulator: choosing three photos at once including HEIC, painting a cutout, styling, placing.

### Measured (Android 17 emulator on a busy Mac, not a phone)
- Finding subjects: 3.4 to 7.0 s for a photo, including loading models. A further tap: 0.5 s.
- Drawing a styled sticker: 0.3 to 0.6 s, once; after that it is a file.
- Release app: 67 MB, up from 5 MB, nearly all models and their runtime.

### Not verified
- Automatic cutouts on iOS: Vision refuses to run in the simulator. The same request works on macOS. Needs an iPhone.
- The iOS camera. Real-phone speed and memory on Android.
- The rule that skips a wall or floor as the first guess has a unit test for its measure, but was not re-run on the room
  photo that prompted it.
- Canvas speed was not measured again after Phase 2.
- Negative prompts: the engine supports them, but nothing in the app uses them yet.

### Known gaps
- If Android kills the app while the camera is open, that photo is lost.
- Cutouts are limited to 1600 px even when the photo is larger.

## Done: release preparation

MIT licence, privacy policy, and Settings > About with the version, links and every licence. CI for tests and both Android
builds, and an iOS build run by hand, with checks on permissions and the licence list. Release signing and a workflow that publishes releases
(`docs/RELEASING.md`). An iOS privacy manifest.

### Verified
- Android 17 emulator, minified release: the About section, the licence list, and opening licence texts.
- Release signing with a throwaway key.
- Cutting a subject out of a photo in that same release build.
- On GitHub, CI passes on `main`, and the Release workflow has built, signed with the release key and published 0.2.0,
  0.3.0, 0.4.0 and 0.5.0.
- iOS builds for the simulator with CI's command, and the app contains its licence list and privacy manifest.

### Not verified
- The iOS workflow (`ios.yml`), which has never been started on GitHub.
- The licence screen on iOS has not been opened; the app was only launched.
- App Store submission. There is no Apple team.
- The unsigned `.ipa` of 0.7.0 (`scripts/publish-ios.sh`): installing it with AltStore, SideStore or Sideloadly, and running it on a device. Its
  release build launches and shows the library in the simulator.

## Done: exporting one piece

"Export" in a piece's long-press menu and in Adjust opens a screen with a preview, a background or none, the canvas size
(presets or typed, 16 to 4096 px a side) and a margin. Android saves to Pictures/Collector or shares; iOS uses the share
sheet, which also saves to Photos. PNG when anything is transparent, otherwise JPEG. Rotation and opacity are left out.

### Verified
- Unit tests for the frame sizes and placement.
- Android 17 emulator: photo as it is, square and transparent, 9:16 with background and margin, a sticker, typed sizes in
  and out of range, opening the share sheet, landscape. The saved files' size, transparency and lack of location were
  checked. Saving also in the minified release build.
- Android 10 emulator: a 12 MP photo as it is and on a 4000 px square, and the layout on a small screen.

### Not verified
- Exporting on iOS: it builds and the app launches, but the export screen, share sheet and saving have not been tried.
- What other apps do with a shared picture.

### Known gaps
- One piece at a time: no export of several pieces or of a whole collection. Stickers have at most 1280 px of detail (1600 unstyled);
  larger canvases enlarge them.

## In progress: Phase 3

Built: text, sticky notes, pen, highlighter, eraser, shapes, arrows and lines that stay attached, tape, links and groups.

### Verified
- Unit tests: storage of every new type, stroke thinning, drawing gestures, attached lines, groups in random undo sessions, link addresses.
- Android 17 emulator, debug: adding each of them, editing and restyling a note, moving and duplicating a group, erasing and undo, an
  arrow following its piece before and after a force-kill, the library cover. The log rebuilt the same document each time.
- Android 10 emulator, minified release: note, pen and arrow, and the cover. Links and attached arrows came later and were not in that build.
- iOS: compiles.

### Measured (Android 17 emulator, debug build)
- 700 pen strokes on screen, panning: median frame 16 ms, 101 ms before small pieces were cached.
- About 2,700 mixed pieces on screen: median 38 to 53 ms, while other builds were running.

### Not verified
- Drawing by hand on a phone, a stylus, and the tools on iOS. Opening a link in a browser. Two-finger panning while drawing has unit tests only.

### Left in Phase 3
- Photo adjustments: crop, flip, rounded corners, frames, captions, colour. Checklists in notes, lasso selection, labels on lines,
  bent-at-right-angles connectors, pressure, letter and line spacing.

## Done: more shapes, scraps and editing cutouts

38 shapes, 36 of them also as covers, 30 scraps, four more tape patterns, and "Edit cutout" for any sticker, also without its original photo.

### Verified
- Unit tests: newer kinds keep older apps working, covers fall back, scraps and new shapes in a `.collector` round trip.
- Headless Chrome, local server: every scrap in its picker, a selection of scraps, shapes and all new tapes on the canvas, in a copy link
  and in the viewer. Trimming a cutout on a shared canvas in a browser without the photo; the other browser showed it.
- Two browsers: joining a canvas with 15 photos showed all in 2.9 s (before the fix, none in 38 s); photos added live arrived, and a stamp
  sticker showed for someone joining afresh.
- Android 17 emulator: pickers, a shape, cutting, then trimming and saving a cutout, the log check. Minified release: adding a scrap.
- iOS: compiles.

### Not verified
- Any physical phone, and the new tools on iOS. Cutouts were not run again in the release build.
- Many styled stickers on one canvas in the browser: a single stamp appeared within a second.
- An older app opening a shared canvas with the new pieces.

### Known gaps
- Trimming a sticker without its original photo cuts its tie to that photo for everybody on the canvas. Undo restores it.

## Done: portable sharing (Phase 6)

"Share" in a collection's menu makes a `.collector` file, with original photos and history as options. "Open a Collector file" in the library's
add menu, or opening or sharing the file from another app, adds an editable copy. The format is in `docs/DOCUMENT_FORMAT.md`.

### Verified
- Unit tests: round trips of every type, groups, order, look and history, what is left out, and refusing damaged and hostile files.
- Android 17 emulator, debug: export by default and with history, opening by intent, and trimming a sticker that came without its photo.
  A JPEG with a made-up location came out without it, still upright; a GIF was redrawn.
- Android 17 emulator, minified release: export, import with the file picker, from Files, and shared between the debug and release apps in both directions; undo of an
  imported history; refusing a cut-off file and a file that isn't Collector's.
- iPhone simulator: opening a file made on Android, and refusing a cut-off one.

### Not verified
- Any physical phone. Sending through mail or chat apps, which may rename the file or change its type.
- On iOS: exporting, the share sheet and the file picker. They compile.
- HEIC photos, very large collections, a full disk, and cancelling halfway.

### Known gaps
- Import takes about twice the file's size in free space while it runs.
- If the app is killed at the moment an import is saved, a picture file can stay behind unused.
- Files with the general type `application/octet-stream` also offer Collector, because many apps send `.collector` files that way.

## Done: sharing by link (Phases 7 and 8)

Share > Link uploads an encrypted copy and shows a QR code; the link opens in a browser or with "Open a link" in the library's add menu.
Settings > Shared links lists them, to copy or turn off. All of it is hidden while `collector.server` is empty. The server and
web page are in `backend/`, online since 2026-12-27 and not yet in a released version.

### Verified, upgrading from 0.4.0
- Android 17 emulator, debug builds: a 0.4.0 collection opens unchanged, its log still rebuilds it, and undo reaches steps made before.

### Verified, against the live server
- Android 17 emulator, minified release: open a link, make one, turn it off. That link opened in Chrome.
- Refusing a stranger's request to delete. The domain's rate limiting rule blocked after about 100 requests in 10 seconds.

### Verified, against the server running locally
- Server tests: upload, publish, revoke, expiry, owner checks, wrong sizes, limits per visitor and in total.
- App tests: retries, a lost answer, cancelling, refusals. The browser, JVM and iOS produce the same encrypted bytes.
- Android 17 emulator, debug: make a link with a styled sticker, a 12 MP photo's cutout and 80 other pieces; read its QR code with macOS; open it
  in Chrome and in the app; turn it off; being offline. Minified release with plain HTTP allowed for the test: open a link, make one, cut out a photo.
- Chrome: every type of piece, dragging, wheel and pinch zoom, saving a copy, a phone-sized window, and incomplete, wrong and expired links.
- iOS simulator: uploading, downloading and turning off through the real network code, in a test. The app builds.
- MediaPipe can't send its statistics when the app has network access: its uploader is no longer registered.

### Not verified
- Cloudflare's daily limits, expiry on the live server, and many people at once.
- Safari and Firefox, physical phones, slow or changing networks, the link screens on iOS, a collection near 50 MiB.
- The upgrade from 0.4.0 on a physical phone or on iOS.

### Known gaps
- On iOS a tapped link opens the browser: it needs an Apple Developer team and an `apple-app-site-association` file.
- On Android a tapped link opens the app only in builds signed with the release key. Tested with verification set by hand.
- The web page uses its own paper colour when a collection has none chosen; in the app it follows the theme.
- The upload stops if the app is closed.

## Editing together in the app (Phase 10)

More > Edit together, or Share > Together, makes a shared canvas; others paste its link under "Open a link". The badge at the top opens the
people, the link and Stop sharing or Leave.

Checked, against a local server:

- Two Android 17 emulators, debug: invite, join, photos both ways, undo that leaves the other person's work alone, edits made while the server
  was down and after a forced stop, leaving right after an edit, someone else's selection, ending the share and keeping a copy.
- Unit tests for the checks on received edits, leaving and joining in storage, and who is here.
- The iOS app builds.

Not checked: real phones, iOS screens, two versions of the app in one canvas, many people at once, a full room in the app, Cloudflare's cost of presence.

## Done: the web app

The app itself in a browser, at `/app/` on the links server. Deployed on 27 December 2026. How it stores things is in `docs/ARCHITECTURE.md`.

### Verified, headless Chrome on macOS against the server running locally, production build
- Creating a collection, importing a turned JPEG and a transparent PNG, text with Devanagari and an emoji, moving a piece; all there after a reload.
- Exporting a piece, a `.collector` file out and in again, making a link, opening it in the viewer and with "Open a link".
- Undo, wheel panning and zooming, browser back and Escape, a phone-sized window.
- A second tab waits and opens once the first is gone. A full disk, simulated, shows a warning until saving works again.
- The core tests, including saved data over three visits and the same encrypted bytes as the other platforms.
- A room with two people editing and one watching: 120 edits in the same order for all, in a one-off test. A wrong key and a deleted room are told apart.

### Verified, opening links and installing (headless Chrome on macOS, local server, production build; not deployed yet)
- `/` leads to the app. A copy link opens its canvas and lists it once, also when opened twice; with the app open in another tab the viewer shows it.
- An edit link asks for a name the first time and opens directly afterwards.
- Chrome reports no installability errors, the app starts offline, and a new version replaces the old one after closing the app.

### Verified, handing over to the Android app (Android 17 emulator, Chrome 145, debug app and local server)
- A link opened in Chrome goes to the app and opens its canvas there. When Chrome wants a tap first, the page offers the app or the browser.
- `/app/` offers the app, and the button opens it.

### Verified, editing together
- Two browsers and an Android 17 emulator on one canvas, against a local server: pieces, a photo and names arrive everywhere.
- A piece deleted while the server was down reached the others after the page was left and opened again.
- On the live server, two browsers: inviting, joining, editing, reloading and Stop sharing.

### Not verified
- Safari, Firefox, a real phone's browser, a touch screen, a screen reader, very large collections, and a disk that is really full.
- The font route's cache on Cloudflare.
- Handing over to the release app on the live site, and other Android browsers.
- The web app's drawing in Chrome on the Android emulator: it runs, but its canvas stays blank there.
- Actually installing the app, on any system, and links opening in the installed app.
- Opening a browser library saved by the previous version. The migration itself is verified by the build.

### Known gaps
- Browsers on iPhone and iPad can't tell whether the app is installed, so nothing is offered there.
- On iPhone and iPad the installed web app has its own storage, apart from Safari, and tapped links open in Safari.
- No automatic cutouts and no camera. HEIC photos can't be opened.
- Everything runs on one thread, so large photos and exports freeze the page for a moment.
- Safari deletes a site's data after about seven days of use without a visit to it, unless it agrees to keep it.
- Sharing a file says "Share" but downloads it.
