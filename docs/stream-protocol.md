# Stream protocol, as the app uses it

> **At a glance**
>
> - **Starting and ending a game:** the RomM calls that claim a seat, start a game and end it.
> - **One websocket carries it all:** picture, sound, controllers and the seat's own messages.
> - **The seat's settings** and what the app does with each.
> - **The session and room API** each seat runs, for parties and guests.
> - **What the emulators already map** for controllers, and **device facts** that shaped the player.

Facts learned by building the native player. `<origin>` is the server's https origin; a stream seat
("station") lives under a path the server config names, such as `/streaming` or `/streaming2`.
`StreamSession.station(...)` picks it from the session's `host`; never assume `/streaming`.

## Starting and ending a session (RomM API, signed in)

1. `POST /api/streaming/sessions {rom_id, state_id?, save_id?, memory_card_id?, card_import?, disc_file_id?, multiplayer}`
   - 202 `{platform, container, label, rom_name, claimed_at}`
   - 409 = every seat for that console is busy; body `{detail: {message, rom_name, claimed_at, draining}}`.
     RomM runs **one game per person per console** (not per seat): a claim while your own game still beats
     there gets 409 with `message` "You already have a session on this platform" and that game's `rom_name`
     and `claimed_at` (both null when two of your claims race). Someone else's: "Session in use" or "All N
     containers ... are in use". Whose game it is comes from the status route (2); `message` is logged, and read
     for one thing only: a 409 that only says the console is still letting a game go (`Lockout.transitional`:
     `draining`, or the claim it names is one this app run just ended, or "You already have" with a claim the status
     route calls over) is claimed again every 3 s for up to 45 s ("Waiting for the console to free up"); someone
     else's game, or your own still running, is answered at once as before. The 409 names one game only, never a
     person: "No free spot" shows that `rom_name` and takes who plays it from `/api/activity` (`ClaimAnswer.holders`).
   - A claim that finds your own game stale (below) saves and ends it first, up to 30 s inside the claim: the
     app gives the claim POST 45 s, or it gives up while RomM goes on to claim a seat the app doesn't know of.
   - 428 = memory-card decision needed; retry with `card_import: adopt | discard`
   - 400 on `save_id` for emulators that always restore the newest save (Dolphin, PCSX2): retry without it
   - `disc_file_id` = the disc of a multi-disc game folder to start on (a file id from the game's `files`;
     400 "File is not a disc of this ROM" for anything else: `Discs` keeps the app's list equal to RomM's).
     A console with disc swap starts its playlist on that disc. Any other console starts that file alone,
     and with a `state_id` it starts the disc the state was made on instead. **Without `disc_file_id` such a
     console starts a state on the game's first disc, whatever disc the state was made on**, and the state
     list does not say which disc that is: the app remembers the picked disc (`Store.streamDisc`) and names
     it again for states made after that start.
     **A file started alone has its own memory card where the emulator names the card after the started
     file** (PlayStation: `Game (Disc 2).srm` appears beside the restored `Game.srm`, empty), so the game
     page offers no start disc there (`Discs.startsOnAnyDisc`). Their way to another disc is the play menu's
     "Swap disc" row (shown for a multi-disc RetroArch game even when RomM's `supports_disc_swap` is false, as
     for acpc and psx): it opens RetroArch's menu and says to use its Disc Control (Eject Disc, Current Disc
     Index, Insert Disc). The card stays, and RetroArch writes the disc into `Game.ldci`, which RomM keeps with
     the save and restores, so the next start from the playlist is on that disc.
2. Poll `GET /api/streaming/sessions/{platform}/status?claimed_at=` until `host` is set.
   **`host` is JSON null until ready; org.json's `optString` returns the text "null": use `isNull`.**
   Status `ended`, or a 404, means RomM aborted the launch: stop waiting. Its reason (the seat's "rom path does
   not exist") never reaches this route; the game's `missing_from_fs` (`GET /api/roms/{id}`) is checked before
   the claim and again after such an end. Within a minute of this app run ending a game on that console, such an
   end is put down to the seat still closing that game: after 5 s the game is claimed once more, never twice
   (`Lockout.claimOnceMore`).
   **It answers `active` (with `host`) only for the signed-in user's own game, matched on the user id, with no
   admin reach.** So it is how the app proves a running game is yours before offering it back or ending it
   (`StreamSession.ownSession`). It doesn't give the container and doesn't look at staleness.
   Only a 404 or a status other than `active` says the game is over; no answer (or a 5xx) says nothing, and
   `active` with `host` null is your game still starting (`Lockout.ownState`).
3. `POST .../{platform}/heartbeat?container=&claimed_at=` every 15 s or the claim goes stale, starting right
   after the claim: also while the room starts (step 2), when the app reads only the status, not the
   heartbeat's answer (it may not say `active` yet).
   A heartbeat answered 404 (no game of yours by that claim there) asks the status route (2): over ends the game
   on this screen with no further call to RomM; still yours, or no answer, goes on. Before a 404 is believed, the
   server's other address is tried as for no answer (a phone that changed Wi-Fi can meet another server's 404 at the
   old one; `StreamSession.elsewhereMayAnswer`), but a 404 never counts as RomM not answering (`silent`).
   **Stale = 180 s without a heartbeat.** RomM's reaper (every minute, skipped during its restart grace), or
   your next claim on that console, then saves the game and frees the seat; a teardown that fails before the
   stop puts the session back. So a game left behind by an app that died locks you out for about 3 to 4
   minutes, usually, and nothing is lost. The app keeps a note of its last claim (`Store.streamClaim`) and
   offers that game back (Go back in · Save and quit it · Back) instead of "in use".
   **Every control call (heartbeat, save-and-exit, DELETE, save-state, ...) may leave `container` out**: RomM then
   takes your own game in the console's first pool. **Never send it empty**: `container=` with no value is a
   404 (heartbeats then fail silently and RomM ends the game). Without a container always send the exact
   `claimed_at`: RomM's owner check can hand an admin someone else's game, and `claimed_at` tells them apart
   (`StreamSession.query`). A container known only from `/api/activity` (a game another device started) can be
   the wrong one: a control call that named a container and got 404 is asked once more without it, and when that
   goes through the game's calls leave the container out from then on (`StreamSession.control`).
4. End: `POST .../{platform}/save-and-exit?container=&claimed_at= {slot, wait: true}` (slot = the container's
   `autosave_slot`), or release without a state: `DELETE ...?save=false` (without `save=false` RomM still
   saves a state). Also `save-state`, `load-state`, `swap-disc {file_id}`, `join`.
   The answer's `saved` is the save **state** only. A console whose emulator makes none (`supports_live_states`
   false: Switch / Eden, 3DS / Azahar, Wii U / Cemu, PS Vita / Vita3K here) always answers `saved: false`, while the
   seat still exports the game's own save files and RomM files them ("saves synced to library", seen 2026-12-10). So
   the app judges such an end by the answer itself (2xx) and then looks whether the save appeared
   (`StreamSession.saveMayBeLost`, `checkFiled`; the looks are `SavePictureUpload`'s).
   **5.6 can answer an end "busy"** (read in 5.6.0-alpha.1's source, 2027-01-02; not seen on a running server):
   `save-and-exit`, `DELETE` and `join` each take the room's lock (`game_swap.room_held`) and answer 409
   `{"detail": "That session is changing games, try again shortly"}` while something else holds it: a guest's join
   (one call to the seat, 5 s at most), another end of the same game (so a save and quit that got no answer here
   makes the next try "busy" until it is done), RomM's check of who may still play, a change of game (a save and up
   to two launches: minutes). A join also gets it between two games (`swapping`). Nothing was done. The app asks
   again on the waits it has for no answer (3, 6, 10 s) and never releases after it: still busy at the last try, the
   game stays and the player is told (`StreamSession.busy`, `End.busy`; a join says RomM is busy, not that the game
   is closed). 5.5.2 has no such answer; its other 409s (a console in use, "Session has no rom", "That container
   does not support joining") have a different `detail` and mean what they meant.
   RomM answers an end before its seat has quite let the game go. So a claim on a console where this app run
   ended a game under 30 s ago (`Lockout.recent`) first asks the status route (2) for that game once a second, up
   to 20 s, until it calls it over, then waits 2 s more ("Closing <game>" beside the first step).
5. `GET /api/streaming/config`: per console: emulator, `supports_live_states`, `supports_save_picker`,
   `supports_disc_swap`, `max_slots`, `autosave_slot`, container labels. Read it before claiming.
6. `GET /api/streaming/states/{rom_id}` = the states a stream can start from.
   `GET /api/streaming/sessions/joinable[?rom_id]` = games opened to others (never your own).
   `GET /api/streaming/sessions` (every session) is admin-only (`users.read`): not for players, not used.

RomM files a save archive on **every** exit, including "quit without saving" (only the state is skipped),
and with a state it restores the **newest** archive by `updated_at`. A state older than the newest in-game
save boots with the wrong memory card and the game can hang on its next card write. `SaveArchives` and
`StreamActivity.makeRestored` handle this; see the `arcade-diagnose` skill.

RomM never lets an account join its own session. Testing a join needs a second account.

## The stream socket (Selkies over a websocket)

- `wss://<origin><station>/stream/api/websockets?token=T`, subprotocols `selkies`,
  `selkies.token.<base64url(token)>` (`SelkiesSocket.streamPath`, `streamProtocols`). Where any of the app's
  websockets goes (TLS, port, Host header, the home direct route tried once) is `WsRoute`'s.
- Handshake: `AUTH_SUCCESS` → `MODE websockets` → `server_settings`. Video starts only after the client sends
  `SETTINGS,{encoder: h264enc, framerate: 60, video_bitrate: 16000, video_fullcolor: false, video_10bit: false, ...}`
  (`h265enc` for a game played alone where it pays: "The format" below).
  Leaving out the two `false` flags can inherit 4:4:4 10-bit from an earlier browser session, which hardware
  decoders refuse. The host's SETTINGS carry the picture size, as the seat's web client's do: `manual_resolution:
  false, initialClientWidth: 1920, initialClientHeight: 1080` (1280x720 for 720p). Without them the capture opens at
  1024x768 and a later `r,1920x1080` rebuilds the encoder ("Resize requested" in the seat log, sometimes after the first
  1024x768 frames). `r,WxH` resizes the display later; the web client sends it only on a resize, the app only when a
  connection's first frame comes at another size than it asked (a guest never sizes the display).
- Video: H.264 frames with ids. A frame built on an older reference is normal; only frames built on a frame
  we let go are let go too. The host acks as the seat's web client does (`FrameAck`), every 50 ms from a thread of its
  own: `CLIENT_FRAME_ACK <id> <heldMs> <stamp> <bytes>`: the newest frame that arrived, how long it has waited (the
  server takes it off the round trip), the sender's clock in epoch ms with one decimal (one steady clock: the server
  reads the acks' spacing off it), and the bytes of binary messages this socket has taken in (the server reads off it
  what the path still holds). An id always goes with its own frame's arrival: one paired with an earlier frame's time
  shows in the seat log as `Ack of frame N held X ms, past the Y ms since its send: an earlier frame's, no round trip`
  and is thrown away. With the same id and its frame over 1 s old (a still picture), once a second. A malformed ack is
  logged `Malformed CLIENT_FRAME_ACK from ...`.
- Network delay: the app pings its stream socket every 2 s with 8 bytes (its own clock, `SelkiesSocket.pingTimed`) and
  times the echo, which comes behind the picture already on its way (`NetDelay`; host and guest alike: a control frame
  is none of rule 10's host-only messages). The seat measures its own round trip from the acks but never sends it. A
  connection whose first 3 pings get no answer pings no more, and the event log says once a game `Native stream: the
  stream server answers no pings, network delay not measured`.
- The format (`CodecChoice`): `server_settings` carries `settings.encoder.allowed` (the encoders the seat serves, by
  either its graphics card or software) and, once the seat has looked at its graphics card,
  `settings.encoder_backends.value` = `{h264|h265|vp8|vp9|av1: {hardware: "nvenc"|"vaapi"|null, software:
  "x265"|...|null, fullcolor, ten_bit, cbr_streams}}` (stream server source `settings/mod.rs`, `encoder_backends`;
  absent before that probe). `h265enc` in `allowed` and a non-null `h265.hardware` is "this seat encodes H.265 on its
  card", kept per server (`seatHevc.<server>`). When the host's capture changes the seat tells the host alone
  `{"type":"stream_info","displayId":...,"info":{encoder, hardware: bool, codec: "h264"|"h265"|..., ...}}`
  (`stats/mod.rs`, `stream_info_message`; `ws/server.rs`, `publish_stream_info`); H.265 with `hardware: false` moves
  the game back to H.264 and the server counts as without for a day (`encoder_backends` is the seat's probe at its own
  start: it goes on naming `nvenc` after a capture fell back to x265). The seat keeps the host's `encoder` as its own
  default (`ws/server.rs`, `seed_session`), so a game ending on H.265 sends `h264enc` again before it closes. A new `encoder` in a live SETTINGS makes the seat restart
  its capture (frame ids start again, `PIPELINE_RESETTING` to everyone) and send a keyframe in the new format; the app
  reopens its decoder on a keyframe of another codec number (header nibble, `Decoders.mimeOf`) and forgets the decode
  pace learnt for the old one. The move sends the whole SETTINGS the connection opened with, only `encoder` changed
  (the seat applies only the keys that changed). Software H.265 (x265) can't drop a lost frame's references and codes
  a keyframe for each; NVENC can.
- The seat's own figures: `_stats,1` from the controller (the host) asks for `{"type":"stream_stats","displayId":...,
  "stats":{...}}` about once a second until `_stats,0` (a viewer's ask is refused). Each is an average over the time since
  the last: `encode_ms`, `pipeline_ms` (capture to the end of the encode, with `pipeline_min_ms` / `pipeline_max_ms`),
  `send_ms` (capture to the socket, with `send_min_ms` / `send_max_ms`), `wire_median_ms` / `wire_p99_ms`, `rtt_ms`,
  `throttled`, `encoded_fps` and the host's load (stream server source `stats/mod.rs`, `rates`; `ws/server.rs`,
  `send_stream_stats`). The first one after an ask has no encode figures. The app asks only while Debug mode's
  press-to-picture probe runs (`DelayProbe`). The seat never stamps an input, so its part from a press to the first
  changed capture can't be read.
- The bitrate belongs to the game's display, not to a client: one encoder per display, and every player in a
  game watches the same one. The seat takes `video_bitrate` from the controller's (the host's) SETTINGS and
  ignores a viewer's whole SETTINGS ("Ignoring SETTINGS payload from viewer" at debug level; stream server
  source `ws/server.rs`, `apply_client_settings`, read 2026-12-07 on its main branch; the seats run 2.3.0). Its
  allowed range is 100 to 1,000,000 kbps and the seats set no narrower one. The app asks 16000 at 1080p and 8000
  at 720p, times Settings' Picture quality (`StreamPicture.kbps`: Lighter 5/8, Sharper 3/2; not on a metered
  network, never for a guest). A live change exists as the `vb` message; the app does not send it.
- The seat's congestion control steers each display's bitrate from the host's acks (seat log `Congestion
  control[primary]: video bitrate A -> B kbps (round trip ...)`; every connection opens at 4000 kbps and climbs to the
  SETTINGS rate) and tells the client `CC_RATE <kbps>`: not every step, only a rate the display has held for 10 s
  (the seat's own help text; on a still screen that can be a few hundred kbps). The web client keeps the last one for
  a day and opens its next stream there (`ccStartKbps` in SETTINGS); the app does the same from the host's
  connection (`StartRate`: the highest one reached on the kind of network and route the game is on, kept per kind
  (mobile data always counts as the web-address route); a game that changes kind keeps each kind's highest under it,
  and a reconnect on the new kind opens at the rate kept for that kind; never under the seat's 4000, never over what
  is asked; seen 2026-12-07: the seat log's `starting at` line and the end line's `opened at 16000`). The network is
  read again at every connect (`StreamStats.readNetwork`; on a phone or tablet the one the connection is bound to,
  not the default); a change is logged as `Native stream: the network is
  mobile data now (was Wi-Fi)` and, for the host, `Native stream: reconnected on mobile-away (was wifi-home), opens at
  ...`. The end line says `server bitrate last N kbps (lowest M, opened at K)`, or `no bitrate from the server`, and
  ends with `; network <Ethernet|Wi-Fi|mobile data>` (`(changed Nx)` after it when the game changed network).
  **What the seat steers by** (its help text, `--congestion-control`): over the websocket, the queue a display's
  frame round trip shows past the path's own and its jitter; a cut sets the rate to about 0.85 of what was
  delivered. On a Wi-Fi TV the seat log shows many cuts a minute while the round trip stands at its floor
  (`video bitrate 6152 -> 1106 kbps (round trip 11 ms over a 9 ms floor, 1301 kbps delivered ...)`, 95 lines in four
  minutes of an NES game, 2026-12-07) and the picture stayed sharp: a simple picture needs little. Not yet looked
  at with a game that needs its bitrate. `rate_control_mode` is the client's choice (`cbr`, as the app asks, or
  `crf`: constant quality under a peak the same steering sets); `crf` has never been tried from the app.
  `CONNECTION ok|poor` is the web client's mark over the picture; it is in the server's strings but not yet seen on
  our socket. The app logs each turn ("the server finds the connection poor") and counts them in that line.
- A slow decoder (`DecodeGate`, `DecodePace`; the seat's own web client does the same, same numbers, in the cases
  it meets): a frame is let go only once more than 6 frames have stood waiting for the decoder for 250 ms, never a keyframe (frames a decoder
  holds even while it keeps up, which some do before giving a frame out, don't count as waiting: `DecoderHold`); a keyframe
  that finds the decoder behind flushes it and is decoded in place of the backlog. The host sends `LOST_FRAME <id>`
  for each frame let go; a guest, and a host on Android's software decoder (`c2.android.*`, `OMX.google.*`, which
  seem to freeze on a gap in the frames; not yet checked on a device), ask for a keyframe instead; so does anyone after 1 s of frames built on lost ones.
  With others taking the picture, where a frame let go costs everyone a keyframe (a guest, Android's software decoder, a
  frame that doesn't say what it builds on), the backlog may stand 1 s instead (`DecodeGate.SHARED_HOLD_MS`): the web
  client never meets that case. A hardware host's `LOST_FRAME` needs no keyframe there; it costs one only when a viewer
  on Android's software decoder is in the game (its `OLDER` ask, below, spaced by `KeyAsk`), and the host can't tell
  that, so its backlog stands 250 ms as before. The late frames still count for `DecodePace`, so a slow host's pace
  starts in seconds.
- Keyframe asks (`KeyAsk`): a keyframe comes from the one shared encoder and goes to every viewer. Alone, the host
  asks at most every 0.5 s, and asks because the decoder fell behind (`decoder behind`, `frames lost for 1 s`,
  `built on an older frame`) wait 1, 2, 4, then 8 s, back to the base after 30 s without one; alone, the follow-up
  once a second (`still no keyframe`) still goes at the 0.5 s base, so those steps space only the behind asks
  themselves and a keyframe still comes about a second after each. A guest asks at most every 1.5 s (the seat's own
  web client's limit for a shared viewer). With others taking the picture (a guest always is, and so is a phone
  showing a DS lower screen; the host when someone else in the room takes it, `StreamParty.othersSeePicture`: a guest
  TV or phone, a watcher, the stream server's own page, a phone by its TV showing the touch screen, never a phone that
  only talks or is a controller), every ask that mends a
  picture (`frame let go ...`, those three, and `still no keyframe`, the follow-up once a second while it waits for
  the keyframe one of them asked for) waits 3 s, then 6, then 8, back to 3 after 30 s without one. Asks that start a
  picture stay quick: `surface ready`, a decoder restart, `decoder output stopped`, `no picture yet`, `unknown codec`,
  and `no keyframe yet`, their follow-up. Before (2026-12-13), a guest of a host on a software decoder got 38
  keyframes in 186 s, each a burst on its connection. The end line counts them: `N keyframes (S asked here, H held
  back)`; its keyframe reasons count every ask, held ones too. With others taking the picture, a decoder that let a frame go can
  freeze 3 to 8 s until the spaced keyframe comes.
  **What a guest that can't keep up costs the host: nothing measurable** (`tests/device/slowguest.mjs`, 2027-01-02,
  seat image v0.18.0, Mario Kart 64 and a GameCube game, the host timed on a PC): a guest asking a keyframe every
  1.5, 3 or 8 s, one on a 4 or 1.5 Mbit/s line and one that stopped reading all left the host at 54 to 61 fps with
  the same share of late frames as alone. With `cbr` a keyframe is no bigger than another frame (about 35 to 40 KB),
  and a slow guest's own frames are left out for it alone. On 2026-12-07 (another seat image, asks unspaced) 97
  keyframes in 250 s went with 190 dropped frames at the host.
  Whether the seat itself drops a `REQUEST_KEYFRAME` (then a repair is tried again only 3 to 8 s later) is not
  known. Its stream server is a compiled program (`/opt/selkies/bin/selkies`, read 2026-12-13): its strings name a
  throttle for a viewer's `START_VIDEO` and quick resumes, none for `REQUEST_KEYFRAME`, and it counts "key frame
  requests that reached the encoder, per display and cause" (`websockets_keyframe_requests`); its log names no
  keyframe request (three days of games on one seat).
- A frame built on an older one (`DecodeGate.OLDER`, `chainOnly`): after anyone's `LOST_FRAME` the shared encoder
  builds the next frame on an older frame, often the last keyframe (seen in the frame headers, 2026-12-11: id 41807
  built on keyframe 41746, 41808 on 41807, 41810 on 41746 again). Every viewer gets those frames, also one that let
  nothing go. A hardware decoder follows them. Android's software decoder (`c2.android.*`, `OMX.google.*`) draws
  them on the wrong frame and the picture smears until the next keyframe (the phone emulator with its hardware
  decoder off, as the controller of a DS game whose host let frames go; the same frames decoded clean with ffmpeg
  on a PC). On such a decoder a frame not built on the one decoded before it is skipped and a keyframe asked for,
  with the same growing wait as the asks above (`VideoPipe.OLDER_ASK`). Frame ids skip numbers the seat never sent:
  a frame is built on the last one that came, not on id - 1.
- The stream lives only behind the server's reverse proxy, which routes each seat's path (`/streaming`, ...) to its
  container. Plain http works when that proxy serves http (tested 2026-12-18: a plain-http proxy, picture, sound and
  `/ws/room`); the app's routes need no change. RomM's own port answers the stream path
  with its website (`200 text/html`), which the app takes as "this device knows only the home address"
  (`StreamActivity.websiteAnswered`), never as a drop to retry. Another app on the same server says the https
  address in its hangout "here" (`away`); a device that has none saves it once it answers as the same RomM
  (`Library.learnAway`: both heartbeats now, same fingerprint; the address itself comes from a RomM notification, `Presence.awayNamed`, never from the hangout).
- RomM restores the newest save archive of the console's own emulator (`newest_restorable`); `save-and-exit`
  `slot` 0 means the seat's own exit save.
  Once a second the host checks its decoder: after 3 s behind in a row (more than 4 frames waiting on average, or
  any let go) it sends `DECODE_PACE <fps>`, 93% of the frames it decoded (at least 10); after 20 s keeping up it
  asks 10% more, and `DECODE_PACE 0` asks for the stream's full rate again. A new connection says the pace again.
  A pace caps everyone's picture, so a host that decodes nothing (stepped away, its picture hidden, the game ending)
  sends `DECODE_PACE 0` and keeps what it learnt (`DecodePace.rest`): a new connection meanwhile says 0, and the kept
  pace (or a lower one) goes out again only after 3 s behind once it decodes again. The web client keeps its pace
  through a hidden tab; ours is off because a phone away can't decode at all.
  The seats allow 30-60 fps (`SELKIES_FRAMERATE=60,30-60`), and the server raises a pace under 30 to 30: seen
  2026-12-06, an emulator TV asked 12-20 fps and the seat answered `Display 'primary': its client's decoder keeps up
  with 30 fps; capturing at that.` The app still asks its real rate, at least 10, as the web client does; the decode
  gate lets go what still doesn't fit.
- Audio: Opus, 10 ms packets, with a silence gate marker (`[0x01, 0x80]`).
- Input: `js,c|b|a|h|d,<index>,...` (connect, button, axis, heartbeat, disconnect). **`js,h` at least every
  2 s per pad or the server releases its held controls**; the app sends every 500 ms. Quick taps are held
  80 ms or games miss them. Keys `kd,/ku,<X11 keysym>`, mouse `m2,dx,dy,mask,scroll`. Rumble comes back inside a system
  message, `system,{"action":"rumble,<pad>,<strong>,<weak>,<ms>"}` (seen 2026-12-10, both seats); `WsSlot.unwrap` hands
  every reader the bare `rumble,...` (until 0.27.68 nothing unwrapped it and no game's rumble reached anyone). It goes to real controllers, to phones on the LAN page, and to the controller
  on a phone's own game screen (`StreamTouchPad.rumble`, one motor, at most 400 ms at a time).
- The mouse also has an absolute form, `m,x,y,mask,0`: x and y in the seat's display pixels, mask the
  buttons held (left button = 1). The stream server's own web client sends it whenever the pointer is not
  locked. Keys and mouse are routed by a token map the seat's broker keeps: only the member with
  keyboard-and-mouse control is heard. That is the host unless `assign_mk` handed it to a guest, so a guest's
  `m,` / `m2,` / `kd,` go nowhere. The pointer's shape comes back as a `cursor` message for the client to
  draw; it is not part of the video. (Read from the seat's code, 2026-12-06; live taps 2026-12-10: `seatpad/pad.mjs`
  as host picked a menu item in a DS game and in a Switch game, docked and handheld.)
  The app sends `m,` for two things only, as host: a finger on a DS / 3DS lower screen or a Switch / Vita picture on a phone,
  with Touch on (`StreamTouchPad`, `StreamInput.pointerAt`), and a trackpad on a console with a touch screen, whose
  pointer the app keeps inside that screen and draws itself (`StreamInput.setTouchZone`, `SeatPointer`; a phone's page
  with Touch on is such a trackpad, the whole controller area; the seat's
  `cursor` message is still ignored). Other trackpads (DOS, ScummVM, computers) send `m2,`. The point is mapped to the stream's picture size (the seat's
  display; before the first frame the size SETTINGS asked for), and a tap is held at least 80 ms, as buttons are.
  Eden takes a click on its window as a touch (`touchscreen_enabled=true`, `mouse_enabled=false`), docked too; a
  handheld-only game docked keeps a "remove your system from the dock" banner over the top (skill `arcade-server`).
- What acts on whom (read from the seat's stream server, its log and its own web client, 2026-12-06):
  - `STOP_VIDEO` pauses only the socket that sends it. From a viewer (`PadSeat`): its own feed. From the
    controller (the host) with viewers attached: the controller's feed, the capture keeps running for the others.
    From the controller alone: the stream stops.
  - Backpressure is judged per display from the acks of the clients that are being sent frames. A paused client is
    sent none, so its missing `CLIENT_FRAME_ACK`s don't count.
  - `STOP_AUDIO` is the controller's alone: from a viewer the seat refuses it (`DENIED unauthorized message from
    viewer ...: STOP_AUDIO`, seen live 2026-12-10). So a seat connection (`SeatLink`: `PadSeat`) takes in
    the game's sound, about 16 KB/s, and drops it: the TV plays it from its own connection. Nothing in the protocol
    stops it for one viewer.
  - `START_VIDEO` exists. From a viewer it sends a reset and a keyframe on the shared encoder, so every viewer gets
    it (quick repeats are throttled); from the controller it reconfigures or asks for a keyframe. The app never sends it.
  - `LOST_FRAME` acts on the shared encoder: it stops predicting from that frame for everyone. With almost every
    frame reported lost it has nothing left to predict from and sends keyframes, to every viewer.
  - `DECODE_PACE <fps>` sets the frame rate the display is captured at ("its client's decoder keeps up with N fps"),
    so it is the host's alone. `0` takes it off ("capturing at the chosen N fps again"). Whether it outlives the
    client that sent it is not known, so the app takes it off itself before it stops decoding.
  - A host whose slot goes to someone else ("watching") stays the display's controller: its acks, `LOST_FRAME`s and
    `DECODE_PACE` still act on the shared encoder.
- A phone or tablet whose player steps away from a game (the 2-minute wait, `StreamActivity.goAway`) keeps its
  stream socket, seats and `js,h` heartbeats. A host whose game others may be watching (open to others, a party game,
  someone in the room) still sends no `STOP_VIDEO` and keeps acking, dropping the frames unseen; a guest, or a host
  alone, sends `STOP_VIDEO` and stops acking. By the facts above a host could pause too, but that is not yet checked
  live. Coming back always opens a new connection (no `START_VIDEO` relied on).
- Seats: `AUTH_SUCCESS` / `ROLE_UPDATE {role, slot}` (`slot` a number or a list, 1-based; read in one place,
  `StationApi.slots`). A member holds none, one or **several** gamepad slots, and the server refuses any other index
  (`DENIED gamepad input from ...: js,h,1 is not for a slot it holds` in the seat's log). A `js,` message's index is the
  stream's gamepad index (slot - 1) whichever of its slots it is. The app keeps each running player on the seat it
  plays on (`StreamInput.seatMap`) and fills free seats in order for new players. **No `js,` message goes out before
  the first seat message** (`StreamInput.seated`): pads are announced once the seat is known. A host that gets no
  readable seat within 3 s takes every index. A host told `slot: null` on a server that once gave a host a slot of its
  own (`Store.hostHoldsSlot`) gave its slot to a guest (a phone by the TV took player 1): it holds none, and its players
  ask for slots as below; with nobody playing there it asks for one itself once nobody holds player 1 (its own seat
  back).
- **The host's extra local players share its connection.** In the room, the controller (the host) sends
  `{"action": "assign_slot", "viewer_public_id": <our own publicId, the controller line's>, "slot": N}` with the lowest
  N nobody in the room holds (`RoomLink.claimOwn`); the stream socket answers within milliseconds with
  `ROLE_UPDATE,{"role":"controller","slot":[1,2]}`, the room with `gamepad_change` ("Gamepad 2 was assigned to
  Controller.", ignored) and a `state_update` whose controller line has `"slot": [1, 2]`. `{"action": "release_slot",
  "slot": N}` (controller only; frees slot N from whoever holds it, its holder keeps the others) gives one back:
  `ROLE_UPDATE` with the shorter list, and the seat lets that pad go itself (`disassociated from persistent virtual
  gamepad slot 1`), so the app sends no `js,d` there. On this server `assign_slot` **adds** a slot beside those held
  and first takes it from whoever had it: the app sends it only for a free slot and never moves a player with it
  (`null` first would be the way). The slots belong to the controller's token: they outlive its stream socket
  (the next `AUTH_SUCCESS` says `"slot":[1,2]`) and its room socket (a viewer's slots go when its room socket closes;
  the controller's stay). When it holds several, a slot added or given back doesn't touch the pads on the others
  (seat log: `slot change: 1 -> [1,2]` leaves pad 0 associated). When to ask and give back: `docs/streaming.md`,
  "Seats and input". Proven on seat 2 without the app, 2026-12-10: both pads moved in `sdl_watch.py`, no `DENIED` until
  a press on the released slot; then in the app on the TV and the phone emulator: one `connected (token` per
  device, `1 -> [1,2]`, three pads on one connection, `[1,2] -> 1` 30 s after a player left, a guest seated as player 3.
  The phone page and `PadSeat` (other devices) still take seats of their own.
- **A guest's extra local players share the guest's connection, given by the host.** `assign_slot` and `release_slot`
  are the controller's actions only (a viewer's are refused), but `assign_slot` adds a slot to *any* member's list,
  and a viewer's stream socket gets `ROLE_UPDATE,{"role":"viewer","slot":[2,3]}` like the host's. So a guest's TV or
  phone with more players than seats asks the host over the room's relay (`FRAME_SEAT`, below) and the host sends
  `{"action": "assign_slot", "viewer_public_id": <that guest's publicId>, "slot": N}` (the lowest N nobody holds or is
  being given, and none past the game's most players when RomM knows it), or answers "none" to that guest. The guest
  gives a slot back the same way and the host sends `release_slot` only for a slot that guest holds besides its last.
  A guest's slots are its room membership's: the server frees all of them when its room socket closes (`room.py`
  disconnect: "<name> disconnected and was unassigned from Gamepads 2 and 3"), so a guest who leaves holds nothing and a
  room reconnect comes back with no seat (the host seats it again, then its extra player asks again). When to ask and
  give back: `docs/streaming.md`, "Seats and input".
- The remote's fallback pad: while no controller, phone or finger pad plays on a TV, its remote's first game key
  announces a plain pad (`js,c,0` named "Gamepad", lazily) on the TV's own seat. The moment someone there drives
  player 1 (with a seat list: anyone there; with every index ours: a player on slot 0), or a guest holds player 1, it
  lets go of held buttons and leaves (`js,d,0`), sent on the old mapping and before the newcomer's `js,c` on the same
  index. It is never in a seat list.
- Guests (joined by invite or RomM join) send no `CLIENT_FRAME_ACK`, `LOST_FRAME`, `DECODE_PACE`, picture size
  (`initialClientWidth` / `Height` in SETTINGS, `r,`) or absolute `m,`.

## The seat's web client's settings, and what the app does with each

The seat's own page (Webstation's side panel) is a remote desktop's panel. The app is a game player: it sets what
a game needs itself and shows a player only choices they can judge. Read from the seat's `selkies --help` and its
page, 2026-12-07 (seat image v0.16.1). The app logs "Stream server settings changed" when the seat's list changes;
go through this table again then.

| The panel | What it does on the seat | The app |
|---|---|---|
| Encoder | the picture's format: H.264, H.265, VP8, VP9, AV1 (NVENC here), JPEG | `h264enc`. (`h265enc` for a game nobody else sees on a seat whose card encodes it and a device that decodes it well is built and off for players: `CodecChoice.FOR_PLAYERS`, `docs/streaming.md`); plays whatever arrives (`VideoPipe`). Same bitrate either way. Measured on the Streamer, same game: H.265 2262 kbps against H.264's 3897 at the same smoothness; AV1 7493 and less even. Not a player's choice |
| Webcam encoder | how a browser's camera is coded into the seat's virtual webcam | not used: cameras go person to person in the party call, never into the seat |
| FullColor 4:4:4, 10-bit Color | finer colour; 10-bit H.264 falls to a software encoder | always sent off: TV hardware decoders take 4:2:0 8-bit only |
| Frames per second | the capture's rate (the seats allow 30-60) | 60; a slow decoder asks for fewer by itself (`DecodePace`). The menu's Frame rate is about showing a 30 fps game evenly, not this |
| Encoder Rate Control Mode | `cbr`: held at the bitrate; `crf`: constant quality under a steered peak | `cbr`, on every connect, so a Debug mode trial of `crf` (`--es settings`) ends with the next game |
| Video Bitrate | the most the picture gets | Settings' Stream picture (1080p / 720p) and Picture quality (Lighter / Standard / Sharper): `StreamPicture.kbps` |
| Turbo (`video_streaming_mode`) | code every frame as a video encoder does, also the unchanged ones | `false` on every connect: the seat keeps a key a client sent until one sends it again, so a Debug mode trial's Turbo ends with the next game. Under a trial's Turbo `EmulatorStop` is off: a dead emulator's desktop streams too |
| Paint-Overs CRF, Paint-Over Burst Frames | how sharp and how fast a still screen is cleaned up | not sent: the seat's defaults (`video_crf` and `use_paint_over_quality` only in a Debug mode trial) |
| CPU Encoding | software encoder instead of the graphics card | never |
| Screen settings (anti-aliasing, cursors, raw pointer, HiDPI, aligned resolution, UI scaling, presets, manual size, scale locally) | a desktop in a browser window | the host names the picture's size (`initialClientWidth` / `Height`); the rest has no meaning for a game on a TV |
| Audio Bitrate | Opus bitrate | 128000 |
| Microphone, Speaker | the browser's devices | Android's own routing; the microphone belongs to the party call |
| Stats | numbers about the stream | the menu's Stats on screen (Off / Simple / Detailed) and the end line |
| Clipboard, Files, Apps | desktop extras | not offered: nothing is copied to or from a seat |
| Sharing (viewer, controller 2-4 links) | fixed links into the seat | Players & invites: invite links per person, phones by code, Open / Closed |
| Touch Gamepad | one generic pad drawn over the browser's picture | a face per console (`TouchFace`, the phone page), and a finger on the DS / 3DS lower screen as the seat's mouse (`m,`). The Switch's touch screen is not passed on |
| Rumble | on or off | on: to controllers and to phones |
| Shortcuts | keyboard shortcuts of the desktop | none |

## The session and room API (per station)

- `GET <station>/api/session/context?token=` → `userToken`, `userRole`, emulator.
  `?invite=` seats an invited guest (401 bad link, 409 game over, 429 full).
- `POST <station>/api/session/invite {permission: participant | readonly}` → `{url}`.
- `POST <station>/api/session/menu` toggles RetroArch's menu (the game is not paused; streams have no pause).
- Room keep-alive: the stream server (uvicorn) pings every 20 s and answers pings. The app pings the room every 15 s
  and, once a ping or pong came, takes 45 s of silence as a dead room and joins again (`RoomLink.ALIVE_MS`,
  `SelkiesSocket.aliveMs`): a half-open room once stayed "connected" for minutes while the host saw the guest gone.
- Room: `wss://<origin><station>/ws/room?token=<userToken>`. `state_update {viewers: [{publicId, username,
  permission, online, mediaId, has_mk}]}`. A viewer only gets the picture while a `controller` is online, so
  the native player must join the room. Actions: `set_username`, `send_chat_message`, `assign_slot`,
  `assign_mk` (the one keyboard-and-mouse seat), `client_resolution` (the app's phone page uses width/height
  as a marker: width 1 talk-only, 2 controller, 3 controller that wants keys; a device in the app that chose says
  width 4 "I watch" or 5 "I play" (`RoomLink.WATCHES` / `PLAYS`; the seat passes both on, seen 2026-12-25); height 1, or, when opened from
  the TV's own QR, the number from that QR (`RoomLink.LOCAL`, 1000 to 16384: the server drops sizes above 16384). Only that number makes a
  phone "by the TV" for that TV, host or guest (`RoomLink.scannedHere`): keyboard and mouse (host only), its game menu,
  and its voice not played on that TV. Every other device in the game plays it, a guest TV included). A phone sends this marker
  only when it joins, and `LOCAL` is new per app run, so the game's claim note keeps both (`tvs`, `phones`): a run
  that goes back into the game takes the earlier numbers too (`RoomLink.keep`) and the phones' markers
  (`RoomLink.seed`), and sends its menu frame once per number.
- An emulator that exits on its own (a crash, exit code -6) is only logged by the seat ("emulator watch: session ...:
  dolphin exited while the session was open"): no room message, the session context still answers, RomM still calls
  the game active, and the seat's status route that says `emulator_alive` needs the broker secret. The stream socket
  stays open (the server keeps talking) and the seat's empty desktop sends nothing: 0 frames, 0 sound packets
  (2026-12-09, 115 s). A running emulator draws every frame, so a still picture sends copies; ScummVM draws only on a
  change. The app ends such a game itself (`EmulatorStop`, `StreamGameOver.stopped`).
- `session_ended` on the room socket: the host quit (the phone page and the app's controller screen end there, and a
  guest's game screen: `StreamGameOver.hostOver`). The seat sends it only once the game's exit has run (its save
  included), after which it closes every room socket; so the host also says so itself first (`0x54`, below).
  Just before it, the seat writes into the room's chat itself: `chat_message` with `sender: "Broker"`, no
  `senderPublicId` and a `messageId` starting `broker-`: to everyone "Session ended. Dumped N save file(s), B bytes;
  <saves uploaded | nothing to upload | the save upload failed, ...>. State saved: True.", and to the controller only a
  detail (the upload URL, an archive path on the seat, an error). Not for players: the app and the phone page drop
  them (`RoomLink.fromServer`); a person's line always has the seat-stamped `senderPublicId`.
- A guest whose stream drops asks whether the host's game still runs: RomM's `GET /api/streaming/sessions/joinable?rom_id`
  (a joined player's game is listed: `host_username`, `platform`, `container`, `rom_id`) and the seat's
  `GET <station>/api/session/context?token=` with its own token (2xx: our place is still there; 401 / 403 / 404 / 409:
  the session is gone, 409 "no active session"). Ended by one and running by neither: the host ended it
  (`HostCheck`).
- The app's controller-only seat (`PadSeat`, a phone as the controller in a game on a TV) takes a seat as the
  phone page's direct mode does: `?invite=` from the TV's code, the room (`set_username`, `client_resolution`
  width 2, height the code's `tv=` number or 1), the stream socket with `STOP_VIDEO` after `AUTH_SUCCESS`, and only
  the gamepad index `AUTH_SUCCESS` / `ROLE_UPDATE` give. It asks for width 3 (keys and mouse) only on the first key
  or mouse touch and only with a `tv=` number, and sends keys and mouse only while its own viewer line says
  `has_mk`. While `0x50` says the TV's menu is open its presses go as `0x51`; Home goes as `0x52`. When its stream
  socket keeps failing it asks `GET <station>/api/session/context?token=`: 401 / 403 / 404 / 409 mean the seat is
  gone (a new one with the same invite), no answer means no network (keep waiting, 2 minutes at most).
  The controller screen (`PadActivity`) believes `0x50` only for a code with a `tv=` number (only then does the
  TV take its `0x51`), and only from the TV carrying that number (`PadSeat.menuWord`), as on the phone page. The TV's local
  code (its Wi-Fi page) goes through `PhoneHub`'s own text protocol instead (`PadLan`), never the stream server: its
  words both ways are one table, `LanWords` (phone.html's LAN mode keeps its own copy).
- A guest arrives with `slot: null`; the host (`RoomLink.seatGuests`) gives the next free slot, never one the
  controller line holds (the TV's own seat, also while nobody plays there; only a phone by that TV may take it), skips
  talk-only people, and unseats someone whose phone has been offline 20 s. A member's `slot` in `state_update` is
  null, a number or a list (a guest's device with several players): every reader takes a list (`RoomLink.slotsOf`).
- Media frames on the room socket: `[8-byte id][type]...`: 1 VP8 (+ key byte), 2 Opus 48 kHz mono, 3 config,
  4 PCM16 16 kHz. `audio_state` / `video_state`, `keyframe_request`. The room sends every member's media to every
  member: there is no way to ask for none, and a member that leaves the room loses its slot (read from the seat's
  `room.py`, 2026-12-09). So a controller phone's room socket (`PadSeat`) takes in everyone's voices and cameras and
  drops them (one camera and one voice: about 7 KB/s, 2026-12-10).
- Seven frame types of our own ride the same relay (the server passes any type on; RomM's web player ignores
  them). `0x50` from a TV (host or guest: every TV in the game sends it), id all zero:
  `[flags][open][TV number hi][lo]`, open 1 while that TV's game menu is open, repeated every 0.7 s while it is, once per number the TV answers to (kept numbers too);
  a phone heeds only the one carrying the number from the QR it scanned. `0x51` from a phone on the https page:
  `[kind][index][value]`, kind 0 button (value 0/1), 1 stick axis (value = hundredths, signed); a TV takes it
  only from a phone whose room number is one of that TV's own (`RoomLink.isLocal`: this run's `RoomLink.LOCAL`, or a
  number kept in the game's claim note from the run before the app closed and went back in; `RoomLink.scannedHere`;
  a guest TV checks it too) and uses it as remote keys for its menu. `0x52` from a phone on the https page opened from a
  TV's QR, when Home is pressed: `[0][TV number hi][lo]` (the QR's `&tv=` number): only the TV whose
  number it carries (`RoomLink.isLocal`, kept numbers included) opens or closes its game menu (frames reach the whole room), and only for a phone
  that scanned it (`scannedHere`; the host also counts three wrong numbers). Home never goes to the seat as Guide from our pages or the app's touch
  controller; a phone away from any TV opens its own page menu instead.
  `0x53` from the app (a TV or a phone) whose tile of a friend's camera waits for its first full picture (the tile was
  just made, or its frames can't be used yet; not when the room says that camera came on, as its first picture is a
  full one and no tile is there yet to take it, while the ask would use up that second):
  `[0][that camera's mediaId, 8 bytes]`. The room has no ask of its own (its `keyframe_request` comes only from the
  server, after it dropped one of that sender's frames), so this rides the relay; only the device with that media id
  answers (`RoomLink.keyAskFor`, then `LocalMedia.keyframe`, at most twice a second), and each asker asks one person
  at most once a second (`KeyAsks`). The phone page doesn't answer it: it sends a full picture every 2 s anyway.
  `0x54` from the host as it ends the game (`RoomLink.sayEnding`, sent before its room socket closes, ahead of any
  backlog of media, which the close drops; a socket's pong goes first too, so a slow upload of cameras never lets the
  server's ping go unanswered): `[0][a JSON word]`, `{pid, party_host, party_game}` when the host is in a party, else `{}`. Heeded
  only when the id the server stamped is the controller's `mediaId` (`state_update`'s controller line): a guest's game
  screen leaves at once ("<host> ended the game"), the app's controller screen ends as on `session_ended`. The pid
  lets a guest outside that party join it from the end card ("Join the party"). Older apps and the phone page skip it.
  `0x55` (`FRAME_SEAT`) between a guest's app and the host's: `[op][slot]`. From a guest: op 1 "one more player seat
  for this device" (slot 0), op 2 "take back slot N" (`RoomLink.askSeat`, `giveBack`). From the host, op 3 "none for
  you": `[3][0][that guest's mediaId, 8 bytes]`, heeded only by that guest and only when the id the server stamped is
  the controller's `mediaId`. The host knows who asked only by the id the server stamped (state_update's `mediaId`),
  never by anything in the frame, and answers only an online `participant` who is not talk-only and already holds a
  seat. The grant itself is the room's own `assign_slot`. Older apps, the phone page and RomM's web player skip the
  type: a guest whose host never answers waits (three asks, then one a minute) and says so in its event log.
  `0x56` (`FRAME_TOUCH`) from a phone on the https page opened from a TV's QR, or the app's controller screen
  (`PadSeat.touchBytes`), with the bar's Touch on (a console the TV touches with its mouse: 3DS, Switch, Vita;
  `PadTouch.touchKind` "mouse"; the DS's Touch is its own pointer, right stick and R2, sent as any pad's):
  `[held][TV number hi][lo][dx hi][lo][dy hi][lo]`, dx / dy signed,
  held 1 while touching. Only the TV whose number it carries, only for a phone that scanned it, and only as host,
  moves its ring by dx / dy and touches with its own mouse (`StreamParty.roomTouch`: the seat hears only the host's
  mouse, so a phone by a guest TV gets no touch). The button is the holding phone's (`StreamParty.HeldTouch`): a
  phone holding a touch says `held` 1 again every second (`PadSeat` beat, phone.html), and the TV lets go after
  3.5 s without a word from it or when it leaves the room; another phone's release never lets go. A phone on the TV's Wi-Fi page sends the same as `m,` / `mb,`
  (the app's controller screen there: `PadLan.touch`).
  `0x57` (`FRAME_SCREEN`), DS and 3DS, between the app's controller screen and the TV whose code it scanned:
  `[op][TV number hi][lo]`. From the phone (`PadSeat.screenBytes`): op 0 "I don't show the console's touch screen"
  (also the question: sent up to five times, 2 s apart, until the TV answered), op 1 "I show it" (said again every
  2 s, `PadSeat.SCREEN_MS`). From the TV, op 2: "I touch for you" (`StreamParty.roomScreen`: only the TV whose number
  it carries, only for a phone that scanned it, only as host, only a console with a lower screen, `PadScreen.has`).
  A phone shows the lower screen only after an op 2; a TV on an older app, or a guest's, never answers and the phone's
  Touch stays the surface that `0x56` describes. While any phone says op 1 the TV shows the upper screen alone
  (`StreamParty.touchScreenElsewhere`); a phone that said op 0, or nothing for `SCREEN_GONE_MS` (three beats and a
  half second), no longer counts.
  `0x58` (`FRAME_TOUCH_AT`) from such a phone: `[held][TV number hi][lo][u hi][lo][v hi][lo]`, u / v 0..65535 across
  the console's touch screen (not the stream's picture), held 1 while the finger is down. The same TV, the same
  conditions, puts its own mouse there (`StreamParty.touchAt`, `StreamTouchPad.desk`, `StreamInput.pointerAt`).
  The phone page sends neither.
- A device never counts itself among the others: the host is the `controller` line; a guest knows its own line by
  the session context's `userPublicId` (one in by an invite link: the seat the link gave, when the context has none),
  `RoomLink.isMe`: not in the list of others, nor told it joined. The relay never sends a sender's frames back to it.
  A guest in by an invite link says its name (`set_username`, on every room open) as the phone page does: the one it
  is signed in with on its own server, read before it connects (`StreamActivity.guestName`; a cold start knows none
  yet); without
  it the server makes one up ("User-402").

## What each emulator already maps

The seats map controllers per console (RetroArch cores, Dolphin, PCSX2, Azahar, Cemu), so the app adds only
per-controller options (swap A/B and X/Y, invert Y). GameCube pads 2-4 use evdev names that look different
from pad 1 but are the same physical layout: don't "align" them.

The two consoles with a touch screen, as the seats set them up (read from their config, 2026-12-06):
- DS / DSi: melonDS DS in RetroArch. The broker's core options turn its on-screen labels off and set the
  microphone; they leave the touch mode at the core's default, which takes both RetroArch's pointer (the
  mouse inside the game's picture) and the stick cursor. Default layout: top screen above the lower one,
  256x384 together, no gap.
- 3DS: Azahar on its own (not a RetroArch core), fullscreen, layout 0: the 400x240 top screen above a
  centred 320x240 lower screen. Its touch input is the window's mouse (a left click on the lower screen).
  It runs as a New 3DS (`is_new_3ds=true`) and its profile binds the C-Stick to the pad's right stick and ZL / ZR
  to the triggers (`qt-config.ini` `profiles\1\c_stick`, `button_zl`, `button_zr`; the same on all three seats,
  read 2026-12-11), so the 3DS face has them: a stick on axes 2 / 3 and buttons 6 / 7.

Phone pads are generated per console family from one description (positions at 844x390, the gamepad index
each control sends, keys, pointer) so they match what each core reads.

## Device facts that shaped the player

- Google TV Streamer: 32-bit, hardware low-latency H.264 decoder, a low-latency (MMAP) audio output the
  WebView never uses; `OnFrameRenderedListener` stops reporting partway, so "frames shown" falls back to
  frames handed to the screen.
- Fire TV Stick 4K (Android 7.1): no low-latency decoder or audio output; sound goes through a plain
  AudioTrack with a queue that grows only on dropouts. Surround "Best Available" re-encodes app sound and
  adds delay; PCM is faster. 2.4 GHz Wi-Fi stalls cause most of its dropped frames.
- This server's encoder is constant-bitrate: a 30 fps game's repeated frames are not tiny, so 30 fps is
  detected by the small/large rhythm as well as by tiny copies.
- `MediaCodec.stop()` must not be called while holding a lock the frame-rendered callback also takes (a real
  quit deadlock on Android 7).
