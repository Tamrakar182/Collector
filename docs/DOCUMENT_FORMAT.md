# The `.collector` file

One collection in one file, to give to somebody else. It opens as an editable copy with new ids. `core/portable` writes and reads it;
links and device-to-device sharing should carry the same file.

- A plain ZIP: stored or deflated entries, no encryption, no ZIP64. Any ZIP tool can open it.
- MIME type `application/vnd.np.com.manjultamrakar.collector+zip`, extension `collector`. This is version 1.

| Entry | Contents |
|---|---|
| `manifest.json` | First. `format` (`"collector"`), `version`, `app`, counts of `elements`, `assets` and `operations`, and whether `originals` and `history` are included |
| `document.json` | `title`, `appearance`, `elements`, and `assets` with the type, size in pixels and size in bytes of each picture |
| `assets/<sha256>` | Pictures: JPEG, PNG or WebP. The name is the hash of the bytes in the file |
| `preview.webp` | Optional cover, for whoever shows the file without opening it. Collector ignores it and draws its own |
| `history/start.json`, `history/operations.jsonl` | Only with history: the title and appearance at the start, then one `CanvasOperation` per line |

Element contents are the ones the app stores (`StickerContent`, `Creative.kt` and so on). Ids inside the file are only names
(`e000001`, `g000001`), so a file doesn't reveal ids from the sender's device.

## What is shared

| | Default | Original photos | History |
|---|---|---|---|
| Visible pieces, title, look | Yes | Yes | Yes |
| Photo a sticker was cut from, and its mask | No | Yes | Yes |
| Hidden pieces | No | No | Yes |
| Deleted pieces, old titles, when each change was made | No | No | Yes |
| Device id, contributor ids, location and other photo metadata | No | No | No |

- Without originals, a sticker's cutout also stands in for its photo and mask. It can be trimmed further, but not extended.
- JPEG, PNG and WebP lose their metadata without being compressed again; colour profile and orientation stay. Other formats are redrawn, at
  most 4096 px a side. Cleaning changes the bytes, so a picture's hash differs from the one on the sender's device.
- Pictures used by a type this version doesn't know are included only with originals, because it can't tell what they show.
- The file isn't encrypted. Whoever has it can read it.

Files uploaded for a link also hold `view/index.json`, for the web page only: a ready-made picture and its margins for each styled
sticker (`view/0`, `view/1` …), the outlines of the shapes used, as cubic curves in a box from -0.5 to 0.5, and the layers of the scraps used, as SVG paths. Importing ignores
them.

## Opening one

A file is untrusted. It is copied, checked in full, then saved in one transaction; if anything is wrong, nothing is added.

- Entry names must be relative, without `..`, backslashes or duplicates. Unknown entries are ignored.
- Every picture must match its hash, be a JPEG, PNG or WebP, and be the declared size before it is decoded.
- Numbers must be finite and within range, ids unique, and pictures present. A link must be `http` or `https`; nothing is fetched.
- A history must replay to exactly the document in `document.json`.
- Limits are in `PortableLimits`: 2 GiB file, 3 GiB unpacked, 20,000 entries, 50,000 pieces, 100,000 operations, among others. Export applies
  the same limits, so Collector doesn't write a file it would refuse.

Ids are replaced with new ones on import. That includes references: any content field whose name ends in `Id` or `Ids`.

## Changing the format

- **A new field** needs a default. Older versions ignore it.
- **A new element type** needs no new version. Older versions keep it and draw a placeholder. Name fields that refer to elements or
  pictures `...Id` or `...Ids`.
- **A new kind of operation** needs a new version, because older versions can't replay it.
- **Anything that changes the meaning of a field** needs a new version, and code that still reads the old one.
- Collector refuses files from a newer version and says to update.
- A field that hides part of something, such as a crop, must be considered in the default export, which must not contain what is hidden.
