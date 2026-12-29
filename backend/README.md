# Collector links

A Cloudflare Worker that keeps encrypted copies of collections for a limited time, and the web page that shows them.
Online at `collector.manjultamrakar.com.np` since 27 December 2026.

```
app:     .collector file ─► encrypt ─► upload ─► link with the key after the #
browser: open link ─► web app ─► download ─► decrypt ─► keep in the library
```

## What the server knows

A link looks like `https://<host>/c/<id>#1.<secret>`. Browsers don't send what follows the `#`, so the server never gets the secret.

- **It stores:** sealed chunks, their size, when the link ends, and a hash of the owner's token.
- **It can see:** the address and time of each request, like any server. Collector's code logs nothing, and Workers logs are off.
  Limits per visitor use a hash of the address with a salt that changes and is deleted daily.
- **It can't see:** titles, text, photos or how many pieces there are.
- **What this doesn't cover:** anyone with the whole link can open it, and turning it off can't take back saved copies. The server
  also delivers the page that decrypts, so whoever controls the deployment could change it to leak keys.

Encryption: AES-256-GCM per 1 MiB chunk with a random nonce. The key is HKDF-SHA256 of the secret, with the id as salt and
`collector/1/document` as info. The object name, position and whether it is the last chunk are authenticated, so chunks can't be
moved or cut off. `viewer/src/seal.ts` and the app's `core/links` must agree; `LinkSealTest` holds a value made by the former.

## API

| Request | Does |
|---|---|
| `POST /api/shares` `{bytes, days, editors?}` | Reserves space. Returns `id`, `owner`, `expires`, `chunks` |
| `PUT /api/shares/<id>/document/<n>` | Stores a chunk. Needs `Authorization: Bearer <owner>`, like the next one and `DELETE` |
| `POST /api/shares/<id>/publish` | Makes it readable, once every chunk is there |
| `GET /api/shares/<id>` | `bytes`, `chunks`, `expires`, and `renews` if opening it extends it |
| `GET /api/shares/<id>/document/<n>` | A chunk |
| `DELETE /api/shares/<id>` | Deletes everything at once |
| `GET /api/limits` | Largest size and allowed days |
| `GET /api/shares/<id>/live?after=<n>` | WebSocket to a room, see below |
| `GET /app/fonts/<name>` | A Noto font from Google Fonts, for the web app. Nothing else can be fetched |
| `POST /api/shares/<id>/asset/<name>` `{bytes}`, or `.../snapshot/<number>` | Starts storing a photo or snapshot in a room, or says it is there. Returns `attempt` |
| `PUT .../asset/<name>/<n>?attempt=<attempt>` | Stores a chunk; the last one makes it readable. Both need the edit token |
| `GET .../asset/<name>`, `.../snapshot`, and `/<n>` for a chunk | Size and chunks; for snapshots, the newest one's number |

Each link is one `SharedCanvas` Durable Object with its own SQLite database; it deletes itself when the link ends, or after an hour
if the upload was never finished. One `Ledger` object keeps the totals. There is no D1 or R2.

## Rooms

Online since 27 December 2026, not used by the app yet. From one device to another through the live server took 80 ms, also after
40 seconds without edits. The plan is in [`docs/SYNC.md`](../docs/SYNC.md).

A share made with `editors`, the SHA-256 of an edit token, is a room: the uploaded copy is its start, and an ordered log of sealed
edits follows. With `Authorization: Bearer <edit token>` a connection can edit; without it, it only watches. The edit link
`/c/<id>#2.<secret>` holds one secret from which the app derives the token and the key of the view link (`#1.`), so an edit link
gives both and a view link only the latter.

A web page can't set headers on a WebSocket or read why one was refused. It asks for the subprotocol `collector.1` instead and offers the token
as a second one, `bearer.<edit token>`; the server answers with `collector.1` only. The token is never in an address. Such a connection is
always accepted, and closed at once with 4000 plus the HTTP status if it isn't allowed.

All messages are binary. The first byte is the kind; from the server, eight bytes with a number follow.

| Kind | Direction | Rest |
|---|---|---|
| 1 edit | to server | 16-byte edit id, sealed edit |
| 1 edit | from server | number, id, sealed edit |
| 2 accepted | from server | number, id. Only to the sender; the same number again for an edit sent twice |
| 3 refused | from server | reason (1 too large, 2 room full), id. Later edits on this connection are refused too, to keep their order |
| 4 caught up | from server | last number. If the client is behind it, it asks for more |
| 5 more | to server | |
| 6 here | to server | Sealed name, selection and pointer, at most 4 KB. Never stored |
| 6 here | from server | number of the connection, the same. Only to editors |
| 7 left | from server | number of the connection |

The server closes with 4404 (ended), 4403 (watching only), 4429 (more than 200 at once or 20 a second) or 4400 (nonsense). Edits are
at most 1 MiB.

A link made with `days: 90` lasts while it is used: opening it, or joining the room, sets its end to 90 days from then, at most once a day.
A room's log takes its share of `MAX_TOTAL_MIB` one MiB at a time. `MAX_VISITOR_MIB_PER_DAY` limits what one visitor can create in a day.

A room's `document` is the exact state it began with, not a `.collector` file, because importing one gives every piece a new id. Photos
are stored once per room under a keyed hash of their id. Every 500 edits, whoever made that edit stores a snapshot; the server keeps
the last two and empties the edits before the older one, keeping their ids so that an edit sent again is still recognised. Joining
with an older number gives 410 (or closes with 4410), and the app starts over from the newest snapshot.

`MAX_ROOM_OBJECTS_MIB` limits photos and snapshots. `MAX_ROOM_LOG_MIB`, `MAX_ROOM_EDITS` and `MAX_ROOM_PEOPLE` limit a room; its log counts towards the total space.

An edit writes two rows, and a third when it is trimmed. The free plan allows 100,000 a day: about 33,000 edits a day for all rooms together. Rooms
hibernate between messages, so an open but idle canvas costs nothing.

The domain has Cloudflare Web Analytics, which would add its script to the page. `no-transform` in `viewer/public/_headers` prevents that,
and the content policy would block it. Keep both: any script on that page could read the key.

## The web app

`/` redirects to `/app/`. `/c/` links open in the app; the viewer only draws a link itself when the browser can't run the app or the app is
open in another tab. `manifest.webmanifest` makes it installable, and the build writes `/app/sw.js` from `viewer/src/worker.js` with the hash of
every file, for use without a connection. After a deploy, people get the new version once they have closed the app and opened it again.

Chrome on Android tells the page whether the app is installed (`getInstalledRelatedApps`; the app names the site in `asset_statements`, the
manifest names the app). A link is then handed to the app at once, or by a button if Chrome wants a tap first, and `/app/` shows an offer.
Other browsers can't tell, and only release builds with the package name in `viewer/src/seal.ts` are found.

The service worker is off on `localhost`; use `http://127.0.0.1:8787` to try it.

`npm run build` copies the web app to `/app/` if Gradle has built it; `npm run deploy` builds it first and fails without it. It has its own
content policy in `viewer/public/_headers`: WebAssembly, blob addresses, and the one inline style Compose adds, by its hash. The page has
`no-transform` like the viewer; its scripts, WebAssembly and font don't, because that would also turn off compression.

Cloudflare's limits, checked on 27 December 2026: 25 MiB a file (the largest here is 7 MiB) and 20,000 files; requests for files are free. Only
`/api/*` and `/app/fonts/*` run the Worker and count towards its 100,000 a day.

## Working on it

Needs Node 22.22 or later; with fnm, `.node-version` picks it.

```bash
npm install
npm test          # builds the viewer, then runs the API in the real Workers runtime, locally
npm run check     # types
npm run dev       # http://localhost:8787
```

To use it from a debug build on an emulator:

```bash
adb reverse tcp:8787 tcp:8787
./gradlew :androidApp:installDebug -Pcollector.server=http://localhost:8787
```

## Putting it online

1. `npm run deploy`, after `npx wrangler login` if needed. It builds the web app and creates the Worker, both Durable Object classes, the page, and
   `collector.manjultamrakar.com.np` with its DNS record and certificate.
2. Add the rate limiting rule below.
3. Put `https://collector.manjultamrakar.com.np` in `collector.server` in `gradle.properties`, and in `COLLECTOR_SERVER` in both
   configurations of the Xcode project. While these are empty the app hides links and has no network permission.
4. Make a link, open it in a browser, turn it off, and check that it stops working.

The address becomes part of every link, so moving to another one breaks links that are still active.

## Floods and abuse

| Layer | Stops |
|---|---|
| Cloudflare's DDoS protection, always on and unmetered on every plan | Large attacks |
| A rate limiting rule on the domain, added by hand | One address sending many requests, before the Worker runs |
| `PACE` in `wrangler.jsonc`: 300 requests a minute per visitor, in each Cloudflare location | The same, before any storage is touched |
| `Ledger` | Filling the storage: per visitor, per day and in total |
| `workers_dev` and `preview_urls` off | Going around the domain's rules by another address |

The rule, in the dashboard under the domain's Security rules: *URI path starts with `/api/shares`*, more than 100 requests in 10 seconds
from one IP, block for 10 seconds. The free plan has one such rule for the whole domain and can't match a subdomain, so it also covers
that path on the main site.

What remains: many addresses at once, each under the limits, can use up the free plan's 100,000 Worker requests a day. Links then stop
until midnight UTC, along with any other Workers in the account. Static pages keep working. If the account ever moves to a paid plan,
requests over the allowance cost money instead, so set a budget alert first.

Limits are in `wrangler.jsonc`: 50 MiB a link, 4 GiB in all (the free plan allows 5 GB), 20 links a day per visitor and 500 in all. On the
free plan requests fail when a daily allowance is used up. Opening a link uses two requests plus one per MiB; the page itself is free.
