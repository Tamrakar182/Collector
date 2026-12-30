# Architecture

```
gesture ─► GestureMachine ─► EditorState ─► CanvasOperation ─► OperationReducer ─► DocumentState ─► CanvasRenderer
                                 │                 │
                                 │                 └─► DocumentStore: log + projection, one transaction
                                 └─► Analytics (separate database, linked by operation id)
```

## Operation log

The log is the document. `element` and the columns of `document` are a projection kept so opening is fast; they are
written in the same transaction as the operation that changed them, so a crash leaves both or neither.
`DocumentStore.rebuild` recreates the document from the log alone, and tests assert it equals the projection.

| Need | How the log serves it |
|---|---|
| Undo and redo | Append the inverse, or the original again, with `role` and `targetId`. The stack is rebuilt from the log on open. |
| Replay | Gestures store a thinned `MotionPath`. Checkpoints every 200 operations make seeking cheap. |
| Version history | `rebuild(id, upTo)` gives the document after any operation. |
| Sync | Operations have random ids, an actor and a Lamport clock. Appending one twice does nothing. |

**Merging concurrent edits:** `core/sync` rewrites each edit to fit the state it arrives in, field by field, before it is reduced and
stored. Shared canvases also keep unsent edits apart from agreed ones. `LiveCanvas` connects an open editor to its room; [SYNC.md](SYNC.md) has the rules.

Row size: Android cannot read a row over 2 MB, so operations and checkpoints are split into parts.

Assets are files named by SHA-256. `operation_asset` records which operations need them; an asset is only deleted when
no operation in any document mentions it, which is why deleting a photo does not free space until its collection is
deleted forever.

## Rendering

One Compose `Canvas`. Each frame: take the visible elements (from the spatial index, with a margin, reused until the
camera leaves it), draw in z order, then selection and guides. `ImageCache` holds 128, 384, 1024 and 2560 px versions
within a byte budget and returns the best it has immediately. Things under 14 px are drawn flat.

## Gestures

`GestureMachine` turns pointer frames into gestures without knowing about time, UI or elements, so its rules are unit
tested. Dragging something unselected pans: on a crowded canvas there would otherwise be nowhere to pan from.
`TransformSession` accumulates raw finger motion apart from the snapped result, so letting go of a snap never drifts.

## Stickers

A sticker is an element that points at a photo, a mask and a cutout, plus a description of its style. Cutting or splitting
a photo is one `ElementsReplaced` operation; restyling or re-cutting is one `ContentChanged`. Both keep the old and new
content, so undo works, and the log keeps every file they mention. See `SEGMENTATION.md`.

## Text, drawings and other made things

`Creative.kt` holds their contents, `CreativeTools` the tools, `CreativeRenderers` the drawing. A `null` colour means "ink that
suits the paper", so it follows the theme.

- **Strokes.** Every pen stroke is its own element, and strokes drawn in one session share a `groupId`. Undo, erasing and later
  syncing therefore touch one small element, not a growing drawing. Points are thinned before saving.
- **Attached lines.** A line names the elements it starts and ends at. Moving one of those adds the line's new transform to the
  same operation, so one undo restores both. A missing element just leaves the line where it was.
- **Text size** is measured once, at four times its size, and scaled while drawing, so zooming never changes line breaks.
- **Scraps** are drawings in `ScrapArt`, made from one colour. A new kind needs its drawing, usual colour and shelf there.
- **Newer kinds.** Shapes and tapes added after the first release are stored as version 2 of their type, older ones still as version 1, so
  that an older app shows a placeholder only for what it doesn't know. `coverKind` holds covers that `CoverShape` lacks.
- **Stamps.** Pieces under 128 px are drawn once into a small bitmap and reused, up to 48 MB and 64 new ones per frame. Drawing
  700 short strokes as paths took about 100 ms per frame on the emulator.

## On the web

The same app compiled to WebAssembly, served from `/app/` by the link server. A browser has no synchronous storage on the main thread, so:

- `BrowserStorage` keeps SQLite in memory. After a change it compares the database with what was saved, in 16 KiB blocks, and writes the
  changed blocks and files to IndexedDB in one transaction. So a saved database never refers to a photo that isn't saved.
- `BrowserFiles` is an okio file system of blobs. The browser may keep those on disk; one is read through a blob address when needed.
  Only pictures and covers are kept between visits, not exports.
- A save that fails stays on screen until one succeeds, and closing the tab then asks first.
- `navigator.locks` lets one tab in at a time. Others wait, because two copies in memory would overwrite each other.
- Everything runs on one thread, `Dispatchers.IO` included: a large photo blocks the page while it is decoded.
- okio has no zlib here, so `.collector` files are packed with fflate; AES-GCM is noble-ciphers, because WebCrypto is only asynchronous.
- The content policy allows one inline style by its hash: the one Compose adds. After updating Compose, open the page and check the console;
  the new hash is in the message.
- Letters missing from Google Sans Flex come from Noto fonts, through the Worker, so that the browser never contacts Google.
- A shared link's page passes it on to the app, which adds the canvas to the library and opens it. The `received` table remembers which copy came
  from which link. The simple viewer appears instead when the browser can't run the app or another tab has it open.
- The service worker (`backend/viewer/src/worker.js`) stores one complete version of `/app/`, each file checked by its hash, and serves only from
  that. A new version is downloaded in the background and takes over once every tab of the app was closed. It is not used on `localhost`.

Automatic cutouts and the camera are missing. The cutout brushes work.

## Sharing a collection

`CollectionSharer` copies what it needs on the storage lane, then `PortableWriter` makes the file on another thread. On import `PortableReader`
checks everything in a work folder first; `AssetStore.adopt` and `DocumentStore.receive` then save it in one transaction. A shared history is
replayed through the reducer, so it is subject to the same rules as local edits. See `DOCUMENT_FORMAT.md`.

**By link.** The same file, with photos reduced to 2048 px and a `view/` folder for the browser, is encrypted and uploaded by `LinkService` in
`core/links`. Links are kept in the `link` table without a reference to their document, because they outlive it. The server and page are in
[`backend/`](../backend/README.md). `PlatformServices.links` is null when the build has no server address, which hides everything.
