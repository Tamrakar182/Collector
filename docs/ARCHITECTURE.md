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

**Not solved yet:** merging concurrent edits. Payloads store absolute values, so applying two devices' operations in
`CanvasOperation.Order` gives the same result everywhere, but the later one wins for a whole transform. Decide on
per-field merging or a CRDT before starting collaboration.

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
