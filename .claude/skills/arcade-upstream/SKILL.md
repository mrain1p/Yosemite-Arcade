---
name: arcade-upstream
description: Check what changed in RomM (and its stream server) that Yosemite Arcade should adapt to, stop working around, or take advantage of. Use after any RomM update, on the periodic upstream pass, when asked "what's new in RomM", and before relying on a RomM behaviour not yet used. Produces a ranked report; changing code is a separate decision.
---

# Review RomM's changes as its TV client

The app is a client of RomM's API, its website's internals, and its stream server. All three move without
telling us. This pass reads and reports; the owner picks what to build from the report.

## 1. What moved

```bash
gh release list -R rommapp/romm --limit 8
```

```bash
gh pr list -R rommapp/romm --state merged --limit 60 --json number,title,mergedAt
```

The running server's version is on its public `/api/heartbeat`. Read PR bodies only for the surfaces below.

Then the drift check, which compares the API areas the app uses (fields, codes) and the stream config's
capability fields against a snapshot:

```bash
node tests/device/romm-drift.mjs <romm url>
```

`--update` re-takes the snapshot once the differences are understood. The stream-config part reads the app's
signed-in page over DevTools (port 9222, debug mode on).

## 2. Our requests: has one landed?

`design/upstream/watch.md` lists each request filed with RomM, the workaround the app carries because of it,
and the code that goes when it lands. First list every ticket Michael filed, so one he filed in another
session and never added to the table is not missed (add any such ticket to the table):

```bash
gh search issues --author mrain1p --repo rommapp/romm --repo romm-streaming/romm-webstation --repo zortos293/Lichii --json repository,number,title,state,updatedAt
```

He has one GitHub account; `gh auth status` shows it under an old saved label ("mrainone7p"), same account.
Then check each number:

```bash
gh issue view <n> -R rommapp/romm --json state,title,closedAt
```

A closed request is the best finding a pass can have: it means code to delete. Report it first.

## 3. What the app actually consumes

Judge every change against these, in this order:

- **The API calls.** Enumerate them from the code rather than trusting a list:
  `Grep` for `"/api/` across `app/java` (the calls go through `RommApi`). Facts already learned:
  `docs/romm-api.md`.
- **The streaming API and stream server** (`StreamSession`, `SelkiesSocket`, `RoomLink`, `StationApi`):
  `docs/stream-protocol.md`. The app logs "Stream server settings changed: new [...] gone [...]" when the
  server's settings list differs from the last stream.
  When it does, or the seat image changed: read the seat's `selkies --help` again and go through the table
  "The seat's web client's settings, and what the app does with each" in that file, row by row (a new
  setting, a changed default, a row the app now handles differently).
- **The website's internals** that `assets/tv.js` and `assets/padshim.js` reach into: the Vue router, the
  `useGamepad` hook name, the EmulatorJS loader and its `EJS_*` globals, the stream toolbar's classes, the
  play-session keepalive. A front-end refactor breaks these silently.
- **Sockets**: activity and notification event names; netplay room events (the hangout rides on them).
- **Headers on static files** (5.5 locked down the resources folder; a page stored there stopped running).

### The check the PR list will not give you

Read the handler we call and compare it field by field with what the app does with the answer.

- **Field types and nulls.** `host` is JSON null until a stream is ready; `total` is null with `rom_ids`.
- **New fields on answers we already read**: an opportunity nobody announced.
- **Rules RomM applies that the app can't see**: who may notify whom, who may join, which emulators accept a
  `save_id`. Each has surprised us once.

### Opportunity sweep

Once a pass, list what RomM serves that the app never calls, with the sentence it would let a player say.
Known unused as of 5.5.0-beta.3: user avatars, RetroAchievements on roms, per-user screenshots, rom notes,
memory cards, per-rom activity, admin invite links, admin stream containers and desktop sessions,
notification channels, firmware lists.

## 4. Rank and report

1. **Breaks something we use.**
2. **Retires a workaround** (a request of ours landed, or RomM now does it itself).
3. **Adapt**: behaviour changed in a way the app should handle better.
4. **Take advantage**: new endpoints or data.
5. **Watch**: open PRs heading for one of the above.

One paragraph per finding, naming the RomM PR or issue number and the app file it touches. Then update
`design/upstream/watch.md` and, when the owner decides something, `design/backlog.md`.

## Filing a request

Only when the owner asks. Text goes in `design/upstream/romm-requests.md` first; file under his GitHub
account; add the number and the workaround to `watch.md`.
