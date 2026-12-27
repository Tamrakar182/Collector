# Roadmap

The phases of the product brief. [PROGRESS.md](../PROGRESS.md) says what was tested and what is
missing in the finished ones.

| Phase                    | Contents                                                                                          | Status                                                                                                                                                 |
|--------------------------|---------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| 0. Foundation            | Project setup, design system, document and operation model                                        | Done                                                                                                                                                   |
| 1. Infinite canvas       | Library, pan and zoom, import, selection, transforms, layers, undo, saving                        | Done                                                                                                                                                   |
| 2. Collector experience  | Camera, cutouts, sticker styles, original photos kept                                             | Done                                                                                                                                                   |
| 3. Creative elements     | Text, sticky notes, handwriting, drawing, shapes, arrows, connectors, groups, frames, tape, links | In progress                                                                                                                                            |
| 4. Canvas Replay         | Timeline, seeking, playback, timelapse, story mode, annual recap, video export                    | Not started                                                                                                                                            |
| 5. Media                 | Audio, waveforms, short videos, playback, media in replay                                         | Not started                                                                                                                                            |
| 6. Portable sharing      | Export of pictures, regions and stickers, `.collector` files, import checks                       | Partly: single photos, stickers and `.collector` files work, exporting a region is not built                                                           |
| 7. Cloudflare backend    | Workers, Durable Objects, temporary sharing rooms, free deployment                                | Online for links. Rooms come with phase 10                                                                                                             |
| 8. Private sharing       | Encrypted snapshots, expiring links, QR codes, browser viewer, revoking access                    | Done                                                                                                                                                   |
| 9. Peer-to-peer sharing  | Direct transfer between devices, recovery, no asset sent twice                                    | Dropped                                                                                                                                                |
| 10. Collaboration        | Presence, live cursors, syncing operations, resolving conflicts                                   | Built in the app and tested on two Android emulators; live following in the browser is left. The rest is planned in [SYNC.md](SYNC.md) |
| 11. Widgets              | Sticker, collection, canvas and memory widgets                                                    | Not started                                                                                                                                            |
| 12. Production readiness | Performance, memory, accessibility, security review, migrations, recovery tests                   | Not started                                                                                                                                            |

## Decisions

- **2026-12-27: links first send a copy, live editing comes later.** Both use the same Durable
  Object, link and key scheme. D1 is not used:
  every link has its own SQLite database, and nothing needs to be searched across them.
- **2026-12-27: no peer-to-peer transfer.** Links and files cover sharing.
