# Analytics

For debugging, on the device only. Nothing is sent anywhere. The user can
view the log, export
it as JSON lines, clear it or switch it off in Settings.

- Stored in `analytics.db`, apart from the canvases, capped at 20,000 events and 14 days, excluded
  from backups.
- Written in batches off the main thread. Under a flood, events are dropped and counted
  (`analytics.dropped`).
- Attribute values can only be numbers, booleans, enums or tokens matching `[a-z0-9_.-]{1,48}`.
  Exceptions keep class
  names and code locations but not messages, because messages can contain paths.
- `operation_id` joins an event to the edit it is about.

| Event                                                                           | Tells you                                                         |
|---------------------------------------------------------------------------------|-------------------------------------------------------------------|
| `app.started`, `app.previous_exit`, `app.crash`, `app.low_memory`               | Lifecycle; previous exit needs Android 11+                        |
| `screen.shown`                                                                  | Navigation                                                        |
| `document.open`, `document.created`, `document.closed`, `document.trash` …      | Library actions and load time                                     |
| `operation.append`, `operation.saved`, `operation.lost`, `operation.unreadable` | Every edit and how long saving took                               |
| `edit.undo`, `edit.redo`                                                        | Source and kind                                                   |
| `canvas.interaction`                                                            | Frame interval and draw time percentiles for one pan or transform |
| `photos.imported`, `asset.*`, `image.*`                                         | Import results, deduplication, slow and failed decodes, evictions |
| `cutout.*`, `segmentation.*`                                                    | Model load, time to find things, each pick, and what was placed   |
| `sticker.styled`, `sticker.rendered`                                            | Finish chosen and how long drawing it took                        |
| `creative.added`, `creative.styled`, `stroke.erased`                             | Type of text, note, shape, line, tape, stroke, link or scrap; how many strokes were erased |
| `selection.grouped`, `link.opened`                                              | Grouping on or off and its size; that a link was opened, never which |
| `photo.captured`, `photos.received`                                             | Camera, and photos shared from other apps                         |
| `export.opened`, `piece.export`, `piece.exported`                                | Size and time of an export; shape, background, saved or shared    |
| `collection.exported`, `collection.imported`, `document.received`               | Size and time of a `.collector` file, and whether it had originals or history |
| `collection.refused`, `collection.failed`, `collection.cancelled`               | Why a file wasn't made or opened, as a fixed word                 |
| `link.created`, `link.received`, `link.reopened`, `link.revoked`                 | Size, chosen days and time of sharing by link; never the address or key |
| `link.refused`                                                                  | Why the server or a link was refused, as a fixed word            |
| `room.opened`, `document.joined`, `document.left`, `room.restored`               | Editing together: pieces, photos and days; never the address, key or names |
| `room.ended`, `room.failed`, `room.save_failed`, `room.unreadable_edit`, `room.photo_missing`, `room.photo_failed` | Why a shared canvas stopped or something was skipped, as a fixed word |
| `cover.render`, `checkpoint.written`                                            | Background work                                                   |

`<name>.failed` is recorded automatically when a `span` throws. To send events elsewhere later,
implement `Analytics`;
that would need the user's consent and a change to the privacy text in Settings.

Read a debug build's log from a computer:

```bash
adb exec-out run-as np.com.manjultamrakar.collector.debug cat databases/analytics.db > analytics.db   # also -wal and -shm
```
