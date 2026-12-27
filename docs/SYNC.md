# Live editing: the plan

Steps 1 to 5 are built. This is the plan for two or more people editing one canvas at the same time, made alongside link sharing so that
one extends the other. What exists today is a link to a fixed, encrypted copy; see [`backend/README.md`](../backend/README.md).

## What is already in place

| Piece | Now | For live editing |
|---|---|---|
| Durable Object per link (`SharedCanvas`) | Stores one encrypted object, `document` | Also the room: connections and an ordered log. `share.kind` is `copy`; rooms get `room` |
| Storage by object name and chunk | Only `document` | `asset/<name>` for photos, `snapshot/<number>` for compaction |
| Link `/c/<id>#1.<secret>` | One secret, one version | `#2.` for links that can edit. Old links keep working |
| Keys derived from the secret, per object name | `document` | One each for the log, assets and presence |
| Operation log on the device | Random ids, actor, Lamport clock, before and after values | The same operations, sent as they are made |

## Order

The server gives every operation the next number as it arrives and sends it to everyone, including the sender. That order is
the truth; `CanvasOperation.Order` stays only as a check. The server never needs to read an operation, so everything stays
encrypted. Durable Objects handle one event at a time, which makes numbering safe without locks.

- An id the room already has is answered with its existing number, so sending again after a lost connection is harmless.
- A client that connects says the last number it has and gets the rest, or a snapshot and what follows it.
- The seal covers the room and operation id. The client also checks that numbers have no gaps. A dishonest server could still
  reorder or withhold operations; it can't read, change or invent them.

## On the device

Each synced canvas has two states: **agreed** (all numbered operations) and **shown** (agreed, plus own operations not yet
numbered). When one arrives: apply it to agreed, drop it from the waiting list if it was ours, and build shown again from the
waiting ones. Editing never waits for the network, and working offline is just a long waiting list.

`SharedDocument` in `core/sync` holds both; `DocumentStore` saves them (`share`, `wait`, `agree`). The `room` table has the last agreed
number and the agreed title and appearance; `element`, checkpoints and the log hold what is agreed. Waiting operations are in
`operation` with `waiting = 1`, so they keep their photos too, and get a new place in the log when agreed. Numbers have no gaps, so
one per room is enough. The library shows the title and count with waiting edits. A shared canvas refuses the ordinary `append`.
Exported history has the waiting edits at its end.

## Merging

An edit stores values before and after. `CanvasOperation.settledOn(agreed)` rewrites it for the state it arrives in: only fields
where before and after differ are applied, and "before" becomes what was really there. The result is an ordinary operation, so the
reducer, the log format and files stay as they are, and undo after a restart works from the stored log. Every device settles the same
operation on the same state, so all logs are equal. Canvases that aren't shared never settle anything.

| Conflict | Result |
|---|---|
| Different fields of one piece (`x`, `rotation`, a content key, opacity) | Both kept |
| The same field | The later number wins |
| `x` and `y`; `width` and `height`; everything in a sticker but its style | Each treated as one field, or a piece lands where nobody put it. `scale` is separate, so longer text and a resize both hold |
| Text of a note edited by both | Later wins in the first version. Merging letters needs a text CRDT; decide after real use |
| Edited by one, deleted by another | Deleted. Undoing the deletion brings back the piece with the edits that were numbered before it |
| Both add on top | Same `z`; the id decides, as now |
| Both move ends of an attached line | The line's place is worked out from its ends after applying, instead of trusting either value |
| Undo and redo | Only your own operations, and only fields that still have the value you left. If none has, nothing happens |
| Both delete the same piece | The first deletion counts; only its author can undo it |
| Both cut the same photo | Both cuts stay |

`ElementsReplaced` counts as delete plus add for pieces with a new id (cutting a photo), and as an edit for the same id (text that
changes size). Lines rejoined while settling are rounded to 1/1024, because sine and cosine can differ in the last digit between
platforms.

An undo or redo is sent only when everything before it has its number, and its values are then taken again from the settled
operation. Otherwise undoing would put back a value from before the other person's edit.

Known gap: when one person changes a text and another its size, both hold but the box keeps the later one's measurements. The app must
measure again (step 5).

 Unknown operation kinds from a newer app can't be skipped
safely: the canvas becomes read-only with a request to update. `CanvasOperation.version` carries this.

## Photos

Stored once per room, encrypted, under a keyed hash of their id, so the server can't recognise a known picture. An operation is only
sent once its photos are uploaded; others receive it at once and fetch the photo after (`DocumentStore.missingAssets`). A photo that
is missing on the sender's device doesn't hold up its edits. Photos stay until the room ends, because undo can bring them back.

Originals can hold a location or other metadata. The app must hand over a cleaned file (step 5), which then no longer matches the hash
that is its id, so receivers can't check that. They rely on the seal, which only someone with the edit link can make.

## Snapshots

Whoever makes every 500th edit uploads the sealed state. The server keeps the last two and empties the operations before the older one.
A device that is further behind starts over from the newest: its waiting edits stay, but its older history and undo steps go
(`DocumentStore.restore`). A room also begins with such a state, so everyone has the same piece ids. Nobody checks another person's
snapshot; someone with an edit link could spoil a canvas that way, as they could by editing.

## Links and people

- **View link** and **edit link** hold different secrets. The edit secret derives the view secret, never the other way round.
  A separate write token, of which the server stores only a hash, is what allows sending operations.
- Turning off an edit link makes a new room with new keys and moves the others over. Copies already received stay.
- No accounts: a person is a random actor id, a chosen name and a colour, encrypted like the rest.
- Cursors and selections are sent at most three times a second, only while someone else is there, and never stored.
- The browser viewer follows live first. Editing in the browser would need the editor there and is not planned.

## Steps

1. **Merging, on the device only. Done.** Field-by-field settling, undo rules, attached lines. Random sessions with several simulated
   devices, delays, repeats and restarts all end equal; the simulated device in `core/sync` tests is the model for step 2.
2. **Agreed and shown states**, with their migration. **Done.** `EditorState` uses `SharedDocument` for shared canvases.
3. **Rooms. Done.** WebSockets with hibernation, numbering, catching up, limits, edit links; see
   [`backend/README.md`](../backend/README.md#rooms). `RoomClient` in `core/links` connects, reconnects and sends what is waiting.
4. **Photos and snapshots. Done.** `RoomObjects` in `core/links`, `join`, `restore` and `forget` in `DocumentStore`.
5. **In the app. Done.** `LiveCanvas` joins `EditorState`, `SharedDocument` and `RoomClient`; `CollectionSharer` invites,
   joins and leaves. `RoomRules` checks every received edit after settling it on the agreed state, so every device refuses the same
   ones; a refused edit keeps its number and does nothing. Changing those rules, or what an old version can read, would make versions
   disagree: such a change needs a new room version. Photos lose their metadata and are at most 2048 px. The photo a sticker was cut from isn't sent.
6. **The viewer follows live.**

Step 1 also makes merging two edited copies possible.

## Open questions

- Whether Cloudflare's free plan carries it. Edits do: two or three rows each, so about 33,000 a day. Cursors are the risk: at ten messages a second
  they would be 36,000 an hour per person; the app sends at most three, only on changes and while someone else is there. Their pages count 20 messages as one request but don't say whether that holds on the free plan;
  without it, three hours of one person would use up the day. Rooms are also awake while cursors move, about 28 hours a day in all.
  Measure on the real service before step 5, and send cursors less often if needed.
