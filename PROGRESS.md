# Progress

Last updated 2026-12-25. Phases follow the product brief; this file separates what was tested from what was not.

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
- Database migrations: only schema version 1 exists. `schemas/1.db` is the baseline the first migration is checked against.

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
- iOS builds for the simulator with CI's command, and the app contains its licence list and privacy manifest.

### Not verified
- The GitHub workflows, which have only been linted; they first run after a push.
- The licence screen on iOS has not been opened; the app was only launched.
- App Store submission. There is no Apple team, and no release key exists yet.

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

## Next: Phase 3
Text, drawing, sticky notes, shapes, tape, frames and grouping. The brief's photo adjustments (crop, flip, rounded corners,
captions, colour) belong here too.
