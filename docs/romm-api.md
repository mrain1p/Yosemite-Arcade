# RomM facts the app depends on

> **At a glance**
>
> - **What the app relies on RomM for,** in five parts: **sign-in, the library, saves and states, people,** and
>   RomM's **website**.
> - **Checked against RomM 5.4.1 to 5.5.0-beta.3.** After a RomM update, run the drift check before trusting a line.
> - **Where to check:** the parts of RomM's source named below, so any fact can be confirmed again.

Learned against RomM 5.4.1 through 5.5.2; what a real 5.6.0-alpha.1 answered (2027-01-02) is marked so. Source for reference: github.com/rommapp/romm
(`backend/endpoints`, `backend/handler`, `frontend/src`, `docker/nginx`). After a RomM update run the drift
check (see the `arcade-upstream` skill) before trusting any of this.

## Sign-in

- Public: `GET /api/heartbeat` (version, platform folders, OIDC / password-login flags). The platform list
  is the server fingerprint. **On 5.6.0-alpha.1 `FS_PLATFORMS` is empty without a sign-in** (5.5.2 lists it to
  anyone), so every 5.6 looks alike signed out: the app then knows a server by its covers (`Witness`), which both
  versions serve without a sign-in under `/assets/romm/resources/` (404 for one that isn't there).
- Two sign-ins with the same `client_device_identifier` share one device row, and both tokens stay good (5.5.2 and
  5.6.0-alpha.1). Ending the device's sign-ins ends both: with the same RomM saved twice, `Auth.endJob` leaves them
  when another saved entry is the same device there.
- Single sign-on only (`DISABLE_USERPASS_LOGIN=true`, `OIDC_*`; tried with Dex on 5.5, 2027-01-02): the app opens
  RomM's sign-in page in the website view, the provider's pages open there too, and RomM's front page ends it. A new
  device then goes on to the library (`MainActivity.firstRunGoesOn`), which opens the first run's steps.
- On 5.6.0-alpha.1 the `/ws` and `/netplay` sockets refuse a foreign `Origin` (400) and take one that sends none, as
  the app's do.
- Web sign-in: `POST /api/login` with HTTP Basic and header `x-csrftoken` = cookie `romm_csrftoken`.
  Cookies `romm_session` and `romm_csrftoken` belong to one address, so `Auth.shareBoth` copies them between
  a server's home and away addresses. RomM renews a live session with every answer: `Set-Cookie: romm_session=<the
  same id>; Max-Age=1209600` (14 days, `SESSION_MAX_AGE_SECONDS`; seen on 5.5.2, 2026-12-23). The app keeps that
  renewal for the session it already holds (`RommApi.keepSession`), so the cookie on the device lasts as long as
  the session does at RomM; thrown away, it ran out 14 days after the sign-in however often the app was used.
- Device pairing (sign in with a code): `POST /api/auth/device/init {client_device_identifier, name, client,
  platform, client_version, requested_scopes}` → `{device_code, user_code, verification_path, expires_in,
  interval}`; poll `POST /api/auth/device/token {device_code}` (400 `authorization_pending` until approved)
  → `{access_token, ...}`. A signed-in session can approve: `GET /api/auth/device/pending/<CODE>`, then
  `POST /api/auth/device/approve {user_code, approved_scopes}`.
- A key for a friend on another server (measured on 5.5.2, 2026-12-26, an ordinary account on two servers): a
  pairing asked with `requested_scopes: ["me.read"]` and approved with `approved_scopes: ["me.read"]` (a bearer
  token may approve; `init` answers 201) gives a token that reads `GET /api/users/me` (200, with `email`, `role`,
  `ui_settings`, and `current_device_id` = the device row the pairing is filed under) and nothing else: roms,
  platforms, users and the netplay list are 403; `GET /api/client-tokens` lists only itself and it can delete
  itself (`DELETE /api/client-tokens/<id>`, then 401). The account's own token deletes it too. `approve` answers
  `{device_id, device_name}`; a second `device/token` for the same code is 400 `expired_token`. The same
  `client_device_identifier` again uses the device row there is (renamed); a token without `devices.write` cannot
  delete the row (403), so the row outlives the key. `PUT /api/users/<id>` with the form field `ui_settings` (the
  whole object) works with a bearer token.
- The app's normal sign-in does both: web sign-in from the phone page, then approves its own pairing, so it
  holds a cookie **and** a token.
- **CSRF** (measured on 5.5, over the https away address and at home alike): every POST/PUT/DELETE without an
  `Authorization` header must carry a `romm_csrftoken` cookie and the same value as `x-csrftoken`, else 403 with
  the 30-byte body `CSRF token verification failed`, before anything is done. The pair need not belong to the
  session. **Any** `Authorization` header (even a junk Bearer or Basic) skips the check, and a body error (422)
  comes before the sign-in check, so a 422 proves only that CSRF was passed. `device/init` and `device/token` are
  exempt; `/api/login` is not. RomM hands a fresh `romm_csrftoken` (`Path=/; SameSite=lax`) to any request that
  comes without one, `GET /api/heartbeat` included; Starlette reads the last cookie of a name. So the app keeps
  that cookie from any answer of the server's own addresses (`RommApi.keepCsrf`), and a change refused at the
  check is asked once more after a fresh one (`RommApi.freshCsrf`): RomM did nothing with the first.
- A device signed in on the website only (the RomM view, its sign-in panel, a password sign-in whose device
  approval failed) approves its own device sign-in once from the library (`Auth.ensureToken`), with the same web
  session, so it is the same person's. It shows in RomM's devices as "Yosemite Arcade (<model>)". A token held
  while someone else signed in on the website (RomM's own sign-in page in the RomM view) is that other person's:
  RomM answers by the cookie first and by the token where the cookie is missing, so the same check drops it
  (`/api/users/me` asked with the cookie alone and with the token alone) and approves the new person's.
- **Invites** (read in RomM 5.5's `endpoints/user.py`, `handler/auth/base_handler.py`, `utils/validation.py`):
  `POST /api/users/invite-link?role=user&expiration=<s>` (needs `users.write`; the link is
  `<base>/register?token=<JWT>`, payload `sub` = who made it, `type` invite, `role`, `exp`, `jti`; the `jti` lives in
  Redis for the lifetime, so a used or run-out invite is gone there). `POST /api/users/register` with the JSON
  `{username, email, password, token}` (every key required, email may be `""`; a CSRF pair as any POST): from 5.3.1
  the token is checked **first** and not used up (400 `Invite token has already been used or is invalid.`,
  `Invalid token`, `Invalid token type.`), then the username (`Username cannot be empty`, 3 or more ASCII
  `[A-Za-z0-9_-]`), password (6 or more ASCII), email (optional), then `Username X already exists` / `User with email X
  already exists`; only then is the token used up (atomically) and the user made, its username in small letters,
  with the invite's role: 201. So a try with an empty username says whether the invite is still good, without making
  anything (one error line in RomM's log): `PasswordSignIn.inviteState`. Before 5.3.1 the username came first, so
  that try says nothing there. RomM's own sign-up page requires an email; the API doesn't.
- **Live sockets read only the web cookie.** The main Socket.IO namespace and netplay ignore bearer tokens.
  A device with only a token gets no pushes and learns things from polling. (Upstream request filed.)
- RomM's in-browser player redirects a token-only device to `/login?next=...`; that is a sign-in page, not
  "the game ended".

## Library

- `GET /api/roms` filters: `platform_ids`, `collection_id`, `smart_collection_id`, `virtual_collection_id`,
  `favorite`, `last_played`, `search_term`, `rom_ids` (repeated), `group_by_meta_id=true` (one tile per game),
  `with_char_index`, `order_by`, `order_dir`, `limit`, `offset`.
  - A search has **no `order_by`**: RomM ranks by relevance. A name sort with a big limit timed out.
  - With `rom_ids` RomM ignores `order_by` and returns `total: null`.
  - Some of these queries can take minutes shortly after a game was played. Never make a screen wait on them.
- A platform's `rom_count` counts files. Games = the grouped total (`group_by_meta_id=true&limit=1`).
- **The list adds extras unless told not to** (all four default to on; RomM `backend/endpoints/roms/__init__.py`):
  `with_char_index` (A to Z positions), `with_rom_id_index` (the id of every matching game), `with_total`,
  `with_provider_metadata` (5.5.0+: each provider's raw data per game, `igdb_metadata`, `launchbox_metadata`, ...
  and `merged_ra_metadata`; off, they are null and `metadatum` stays; an older RomM ignores the switch).
  Measured 2026-12-07 on 5.5.0-beta.3, 35,363 games: a Home row of 40 is 710 KB as RomM gives it and 342 KB
  without provider data and letters; a search of 38 is 1,247 KB against 169 KB. Everything else in the answer is
  the same (compared field by field; `rom_user`'s dates are "now" for a game with no row of yours and differ on
  every call). `RommApi.lean` sends every list without letters and provider data unless its caller names them
  (`RommApi.withProviders`: `LibraryFeed.page` with extras and `TogetherData.gamesOrNull` read LaunchBox's
  `max_players` and IGDB's `total_rating` first; the two sources disagree in about one game in seven).
  **Leave `with_rom_id_index` alone**: RomM keeps the id list of a query it has just answered and cuts later
  pages from it; off, with nothing kept, a second page took 0.73 s against 0.51 s (Argosy saw two to four times
  slower on 5.1). It is about 5 bytes per matching game in every answer.
- `GET /api/roms/{id}` (files, siblings, metadata, `merged_screenshots`, `youtube_video_id`, manual path),
  `/api/roms/{id}/similar`, `/api/roms/random`, `/api/roms/filter-values` (5.5), `/api/recommendations`.
- A game's pictures in the detail (read on 5.5, 2026-12-07):
  - `merged_screenshots`: the scanned screenshots, already as `/assets/romm/resources/...` paths (only the files
    in RomM's folder; `url_screenshots` are not added). With ScreenScraper first in `scan.priority.artwork` it is
    one picture for most games.
  - Title screen: `ss_metadata.title_screen_path`, else `gamelist_metadata.title_screen_path`, a path relative to
    `/assets/romm/resources/` (e.g. `roms/49/22267/title_screen/title_screen.png`), no `?ts=`. Set for most games
    here (`title_screen` is in `scan.media`). RomM's own continue-playing picture reads it the same way
    (`utils/screenshots.py`). `*_url` beside it is the scraper's address: never used.
  - `user_screenshots`: the caller's own screenshots of the game, newest first, `{id, user_id, file_name,
    download_path, is_gallery, is_public, missing_from_fs, created_at, ...}`. `download_path` is
    `/api/screenshots/{id}/content?...` and needs the sign-in. **Most are not pictures the player took**:
    `is_gallery: false` is a save or state thumbnail (the same picture as the state's `screenshot`), which RomM
    keeps out of its gallery. Only `is_gallery: true` ones (uploaded with `POST /api/screenshots`) are the player's
    own gallery; none existed on this server on 2026-12-07 (144 screenshots, all thumbnails).
  - `all_user_screenshots`: gallery screenshots only, the caller's and other people's public ones, with `username`.
- `PUT /api/roms/{id}/props`: body is the user data directly (now_playing, backlogged, hidden, rating,
  difficulty, completion, status).
- Collections: `GET /api/collections`, `/api/collections/virtual?type=`, favourites =
  `POST|DELETE /api/collections/{favId}/roms {rom_ids}`; creating one is a multipart form (`name`,
  `description`), and a name the account already has answers 409.
  - The Favorites collection is the one with `is_favorite: true`, not a name. **A new account has none.** RomM's
    website makes it on the first heart and so does the app (`Favorites.ensure`): `POST
    /api/collections?is_favorite=true&is_public=false` with the form `name=Favorites`. `is_favorite` and
    `is_public` are query fields, not form fields: in the form they are ignored and a plain collection is made.
- Pictures: `/assets/romm/resources/...`; `?ts=` / `?v=` versions are immutable. **A `?ts=` value can
  contain a space: encode it** (nginx answers 400 to a raw space; `RommApi.open` does it for every request).
  Console art: `/assets/platforms/<slug>.ico`.
- Text fields can be JSON `null` (a rom's `name`, a guest's `username`, a release's `body`). Android's
  `optString` turns that into the word "null" and skips its fallback: read text with `RommApi.str`.
- 5.5 serves the resources folder with a locked-down Content-Security-Policy: pages stored there run no script.

- **Achievements** (5.5+): `GET /api/roms/{id}` carries `ra_id` and `merged_ra_metadata.achievements[]` (`ra_id`, `title`,
  `description`, `points`, `num_awarded`, `badge_path` / `badge_path_lock` under the resources folder, `display_order`).
  On 5.5.2 about 4,900 of 35,000 games have a list; 12,800 have an `ra_id` (RomM fills the list when it matches).
  Who earned what is the person's own `ra_progression` on `/api/users/me` (`results[]` by `rom_ra_id`, each
  `earned_achievements[]` with `ra_id`, `date`, `date_hardcore`), filled by RomM's nightly
  `sync_retroachievements_progress` (04:00) for a person with `ra_username` set. There is no per-game progress
  endpoint. Steam achievements (5.5.2, `merged_steam_metadata.achievements`) need a `STEAM_API_KEY` and Steam games.
  RomM's main branch (after 5.5.2, PR #5049) links a RetroAchievements login for streaming sessions, so games on the
  seats can award them.

## Saves and states

- `GET /api/states?rom_id`, `GET /api/saves?rom_id`, `GET /api/saves/{id}/content` (answers range requests),
  `PUT /api/saves/{id}` with `saveFile` (the only write that moves `updated_at`), `POST /api/saves/delete
  {saves}`. Rewriting and deleting need the `assets.write` scope.
- A stream save archive holds the emulator's whole save folder plus files that change every run, so RomM's
  `content_hash` differs on every quit. Compare the game's own files instead (`SaveArchives`).
- What RomM keeps (5.5, read from its code): every stream exit files a new save archive and none is ever
  removed (only an identical `content_hash` is skipped, which never happens for these). Save states are a
  history too, pruned to the newest `STREAMING_STATE_HISTORY_LIMIT` (default 50) per game and emulator.
  Nothing spares a state from that pruning but a Cloud Sync slot or a channel snapshot holding it: a favourite
  or a label does not (`handler/streaming/states.py`, `prune_state_history`).
- Channels and snapshots (5.5: `/api/channels`, `/api/snapshots`; named save lines with a history, a current
  and pinned snapshots, per-device "held") are for clients that keep saves on the device and sync them. A
  stream does not use them: a streamed game's saves have `channel_id: null` and no `slot`, and the streaming
  code files a new dated archive on every exit instead (read on the server, 5.5.0-beta.3, and in 5.5.1's
  source, 2026-12-07; the test account has 163 saves and no channel). The legacy save API maps a `slot` onto
  a channel by its name (`handler/snapshots/legacy.py`); the app sends no slot.
  So old archives only go when the player removes them (Tidy up on the game page).
- **RomM's in-browser launch screen can pick a stream archive** (5.5.0-beta.3, seen 2026-12-10): its pick (`un()` on
  `/rom/ID/ejs`) is the newest of all the person's saves and the states its core can load, whatever their emulator, so a
  game last streamed starts from `<rom> [retroarch <date>].saves.zip`. EmulatorJS then holds that zip as the game's
  battery save (in IDBFS, `/data/saves/<Core>/<rom>.srm`), and Save and quit's `POST /api/snapshots` sends it back:
  422 `{"detail":{"save":"the bytes are not a SINGLE unit"}}`, so nothing of that session is stored. Every `.zip` save
  on this server came from a stream emulator. tv.js picks the newest non-zip save or usable state instead (or "no
  save"), and takes a zip out of the emulator's save file before a save (`pickUsable`, `noZipSave`).
  **5.6 gives the in-browser PSP emulator real saves, and they are zips** (read in 5.6.0-alpha.1's source,
  `frontend/src/app/_rom/_ejs/ppssppSaves.ts`, 2027-01-02; not seen on a running server): the game's save folders
  (`PSP/SAVEDATA/<folder>/<file>`) packed as `<rom>.zip`, filed with `emulator` and `core` "ppsspp" (the push names
  the EmulatorJS core for both), and unpacked onto the memory stick at the start instead of being written into the
  save file. A seat's archive is told from it by RomM's own mark, the name's end `.saves.zip`
  (`BROKER_ARCHIVE_SUFFIX`, kept through a rename). So tv.js keeps a `.zip` save out unless its name has no
  `.saves.zip` and `/api/saves` says `emulator: "ppsspp"` (`archiveSave`; `tests/browser/pspsaves.mjs`). A zip from
  anything else (a sync client's, on any console) stays out: RomM would write it into the save file as before.
  RomM itself retries a refused snapshot on 409 `hardcore_downgrade`, 404 "Parent snapshot not found" and 400 with
  `missing`; a 409 with a `branch` is stored. tv.js tells the app about any other refusal (`savefail`).
- **A RetroArch game's battery save is filed bare** (read in `handler/streaming/saves.py` on the server and seen
  2026-12-07): when a RetroArch exit archive holds exactly one `.srm` and the seat can import saves, RomM keeps no
  archive but files that `.srm` as an `autosave` version in the core's folder: `emulator` is the core ("mesen"), the
  name `<rom> [2026-12-07_09-18-28-149].srm`, `slot: "autosave"`, and the exit's states go to the state history.
  It is filed only when it differs from the one RomM serves for that core's folder (`served_head`), so a quit with
  nothing saved in the game files nothing, except the core's first quit of a game: nothing is served yet, so the core's
  empty battery save or memory card is filed (test account: Crash Bandicoot, 2Xtreme, Air Hockey, one swanstation `.srm`
  each, the same empty card). It keeps `MAX_SAVES_PER_SLOT`, and a launch with nothing picked restores it when it is
  newer than the newest archive. Archives stay for other emulators and for RetroArch games with no `.srm` or more than one save file. On
  this server: NES (RA Mesen) Zelda filed `.srm`. Other `.srm` saves there (gambatte, mgba, snes9x, swanstation ...)
  look the same; which came from a seat and which from the in-browser player wasn't checked.
  What RomM restores with nothing picked (`default_save`): of every `.srm` of this game and person, whatever its
  emulator name, the one written last (`updated_at`, then id), when that is newer than the newest archive and the seat
  imports saves. A claim's `save_id` may name a bare save: `resolve_save_archive` takes it as an import where the
  console has `supports_save_picker` and its seat's `import_kinds` hold `save` (every RetroArch seat here); elsewhere 400.
  A bare save sits in a channel (`channel_id` set); `POST /api/saves/delete` refuses the whole batch with 409 when a
  channel or branch snapshot holds one of them (none held Zelda's on 2026-12-07). The game page lists bare saves beside
  archives (one tile per `content_hash`), and so does the start screen's in-game save card.
- Deleting a save state: `POST /api/states/delete` with `{"states":[id]}` (200 and the ids; seen 2026-12-11). A
  state RomM's in-browser player made sits in a channel (`channel_id` set) and answers 409 "belongs to a sync
  channel and can't be changed directly"; `DELETE /api/channels/{id}` removes the line but leaves its newest states
  as loose ones (no `channel_id`), which then delete as usual. The app deletes stream states only (`SaveStates`).
- A save's picture (read from RomM 5.5.0-beta.3's code and `/openapi.json`, 2026-12-07). A save or state shows the
  screenshot of the same rom and user whose `file_name` or `file_name_no_ext` equals its own `file_name` or
  `file_name_no_ext` (`db_screenshot_handler.get_screenshot`; the exact stem first, then the newest). `file_name_no_ext`
  drops `.(([a-z]+\.)*\w+)$`, so `.saves.zip` goes whole. RomM's stream pull gives a state its picture
  (`<state stem>.png`) but never an archive or a bare save: measured that day, archives 0 of 34 (Eden), 0 of 87
  (RetroArch NES), 0 of 68 (Dolphin), states 128 of 147.
  `PUT /api/saves/{id}` (multipart, `saveFile` and `screenshotFile` both optional) with `screenshotFile` alone stores the
  picture under the user's screenshots folder (`store_screenshot`): the save and its `updated_at` are untouched, the
  game's `last_played` is set, a screenshot of the same file name is overwritten, `is_public` follows the save, and it
  is no gallery picture. No image-type check on this route. The upload's name is cleaned (`\ / : |` become `-`,
  `* ? " < >` go), so a save whose stem has one of those can't get a matching picture. Needs `assets.write` (device
  tokens approved before the app asked for it don't have it: 403). `POST /api/screenshots?rom_id=` with `screenshotFile`
  is the gallery upload (`is_gallery: true`), never a save's picture. Deleting a save drops its picture unless that is a
  gallery one (`release_thumbnail`). The app uses this for the game's last picture (`SavePictureUpload`); seen working
  2026-12-07 on a bare `.srm` (Zelda: `screenshot` set, `is_gallery: false`, the save's `updated_at` unchanged).

## People

- `GET /api/play-sessions` pages like every list: `limit` is 1 to 1000 (`PageParams`, `endpoints/responses/base.py`);
  more is a 422. The app reads it 1000 at a time (`PlaySessions.readAll`).
- `POST /api/play-sessions` (5.5): every session RomM takes sets the game's `last_played` to its end and `now_playing`
  (`play_session_handler`), so it is what puts a game first in Continue playing; a stream's is recorded by RomM itself
  from claim to end (at least 5 s). RomM's EmulatorJS page starts its clock when Play is pressed, not when the game
  starts, and sends it (keepalive `fetch`) as the page is left; tv.js drops one whose game never started there.
- `GET /api/activity`: every active play session. RomM publishes streams itself (`device_type: streaming`);
  a stream's `device_id` is its container key and `platform_slug` its console. Best effort only: the app uses
  it to name your own game started on another device, never as proof it is yours.
  There is no per-user privacy setting in RomM.
- A profile picture: `PUT /api/users/{id}` as a form with the file field `avatar` (png, jpg, gif, webp; scope
  `me.write`, your own id; every other field left out stays as it is) keeps it as the account's `avatar_path`;
  `GET /api/users/{id}/avatar` serves it to anyone signed in (404 with none). RomM can replace one, never remove it.
  Nothing marks a new picture: `updated_at` on an account moves with every request it makes (seen 5.5.2,
  2026-12-26), so the app keeps its own stamp (`FaceBook`). An ordinary account cannot list users (`users.read`):
  other people's ids come from `/api/activity` (`user_id`, `avatar_path`) and from the hangout's "here".
- `GET /api/users/me`. Notifications (5.5): `GET /api/notifications`, `POST /api/notifications`: anyone can
  notify themselves; only an admin with `users.write` can notify others.
- Socket.IO at `/ws/socket.io/?EIO=4&transport=websocket` (`0` → send `40`; ping `2` → `3`; events
  `42["activity:...` and `42["notifications:...`).
- Netplay rooms at `/netplay/socket.io`: `open-room` needs the web cookie and emulation write; `join-room`
  with the room password needs no sign-in; `data-message` reaches everyone else in the room;
  `webrtc-signal {target}` reaches one connection. The app's hangout is one such room. RomM recycles a
  worker now and then and every socket on it drops at once: reconnecting within seconds is normal.
  `join-room` reads the room, adds the player and writes it back: two joins in the same moment can leave one
  player off the stored list. That player still gets the room's broadcasts but no `webrtc-signal` (RomM relays
  only between listed players), so `Hangout` joins again when a `users-updated` list lacks its own key.
- **RomM 5.6 lets 16 players into a netplay room** (seen on 5.6.0-alpha.1: `open-room` with `maxPlayers` 200 lists
  `max` 16, the 17th `join-room` answers `Room is full`) and leaves a full room out of `/api/netplay/list`, so "not
  listed" is not "not there". `join-room` takes the socket out of the room it is in before it looks at the one asked
  for, and answers in this order: `Room not found`, `Too many password attempts, try again in a minute` (every join
  that sends a password counts, 20 a minute for a room and an address), `Incorrect password`, `Player already in
  room`, `Room is full`. So `Hangout.next` keeps a device in its room (it moves only to an older listed room with
  place for everyone there), asks for the room it was in last before opening one, and `Hangout.full()` is what the
  screens say. More than 16 devices still end up in two rooms (request: rommapp/romm#6249; the real fix is #5850).
  On 5.6 a worker recycle leaves no dead entries in a room (5.5.2 kept half of them).
  Rooms are one Redis hash (`netplay:rooms`) with no expiry. A room is deleted when its last player leaves.
  Nothing a room carries can change after `open-room`: name, password, max players. Messages are relayed
  live and never stored. So a room cannot hold mail for someone who is away; only a member that stays in
  the room can. (Read from RomM `master`, 2026-12-06, `backend/handler/netplay_handler.py` and
  `backend/endpoints/sockets/netplay.py`; not tested on this server's version.)
- `GET /api/config`: `EJS_NETPLAY_ICE_SERVERS` (used for party calls). RomM's default is an empty list
  (`emulatorjs.netplay.ice_servers`, `config_manager.py`, read in 5.5); then `PartyCall` uses public STUN (`PUBLIC_ICE`).

## The website (v2 UI), for the WebView layer

- Router: `document.querySelector('#app').__vue_app__.config.globalProperties.$router`.
- Controller handling in the page (`useGamepad`): D-pad → arrow keys, A → `activeElement.click()`, B → Escape
  then back, Start = account menu. `padshim.js` hides pads from it while a game runs, told by its file in the call's
  stack (`assets/useGamepad-*.js`). Its loop runs only while a pad is in the page (`usePadRafFn`; with none, a probe in
  another file asks once a second), and during play (`storePlaying.playing`) it translates nothing but the
  Select+Start exit hold (5.5.0-beta.3).
- Stream page `/rom/:id/stream`; in-browser player `/rom/:id/ejs` (COOP/COEP only there). Leaving a player
  page triggers RomM's own save-and-exit; reloading `/rom/ID/ejs` loses the core.
- RomM hides Play for in-browser games when the browser has no WebGL.
- EmulatorJS here is RetroArch with `rwebaudio`; `audio_sync` must be off on TVs with large audio blocks.
